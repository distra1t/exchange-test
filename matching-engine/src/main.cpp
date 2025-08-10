#include "core.h"
#include "wire_protocol.h"
#include "tcp_server.h"
#include <iostream>
#include <mutex>
#include <unordered_map>
#include <vector>

int main() {
    // 1. Create the shared resources
    OrderBook order_book(1000000); // Our engine
    TcpServer server;
    std::mutex order_book_mutex; // Mutex to protect the order book

    // Per-client input buffers to handle partial TCP frames
    std::unordered_map<TcpServer::ClientSocket, std::vector<char>> client_buffers;
    std::mutex buffers_mutex;

    // 2. Define server behavior with C++ lambdas

    // When a message is received...
    server.on_message = [&](TcpServer::ClientSocket client, const char* data, size_t length) {
        // Append incoming data to this client's buffer
        {
            std::lock_guard<std::mutex> lock(buffers_mutex);
            auto& buf = client_buffers[client];
            buf.insert(buf.end(), data, data + length);
        }

        // Process complete commands
        while (true) {
            std::vector<char> local_copy;
            {
                std::lock_guard<std::mutex> lock(buffers_mutex);
                auto it = client_buffers.find(client);
                if (it == client_buffers.end()) {
                    return; // No buffer for this client (should not happen)
                }
                auto& buf = it->second;
                if (buf.size() < sizeof(Command)) {
                    break; // Not enough data for a full command yet
                }
                // Copy one Command worth of bytes
                local_copy.assign(buf.begin(), buf.begin() + sizeof(Command));
                // Erase consumed bytes
                buf.erase(buf.begin(), buf.begin() + sizeof(Command));
            }

            const Command* cmd = reinterpret_cast<const Command*>(local_copy.data());
            std::vector<EngineEvent> events;

            // ---- CRITICAL SECTION ----
            // Lock the book while applying commands
            {
                std::lock_guard<std::mutex> lock(order_book_mutex);

                switch (cmd->type) {
                    case CommandType::NewOrder:
                        events = order_book.add_order(cmd->price, cmd->quantity, cmd->side);
                        break;
                    case CommandType::CancelOrder:
                        events = order_book.cancel_order(cmd->order_id);
                        break;
                }
            }

            // Send all resulting events back to the client
            for (const auto& event : events) {
                server.send_to_client(client, reinterpret_cast<const char*>(&event), sizeof(EngineEvent));
            }
        }
    };

    // When a new client connects...
    server.on_connect = [](TcpServer::ClientSocket client) {
        // We need to cast the socket descriptor to a printable type
        std::cout << "Client connected: " << static_cast<uint64_t>(client) << std::endl;
    };

    // When a client disconnects...
    server.on_disconnect = [&](TcpServer::ClientSocket client) {
        std::cout << "Client disconnected: " << static_cast<uint64_t>(client) << std::endl;
        std::lock_guard<std::mutex> lock(buffers_mutex);
        client_buffers.erase(client);
    };

    // 3. Start the server on port 9090 and wait forever
    server.start(9090);

    // Keep the main thread alive
    std::this_thread::sleep_for(std::chrono::hours(24));

    return 0;
}