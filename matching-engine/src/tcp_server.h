#pragma once

#include <functional>
#include <iostream>
#include <string>
#include <vector>
#include <thread>
#include <mutex>
#include <vector>

#ifdef _WIN32
#include <winsock2.h>
#include <ws2tcpip.h>
#pragma comment(lib, "ws2_32.lib")
#else
#include <sys/socket.h>
#include <netinet/in.h>
#include <unistd.h>
#include <arpa/inet.h>
#define SOCKET int
#define INVALID_SOCKET -1
#define SOCKET_ERROR -1
#endif

class TcpServer {
public:
    using ClientSocket = SOCKET;

    // Callbacks for events
    std::function<void(ClientSocket)> on_connect;
    std::function<void(ClientSocket, const char*, size_t)> on_message;
    std::function<void(ClientSocket)> on_disconnect;

    TcpServer() = default;
    ~TcpServer() { stop(); }

    // Start listening on a port
    void start(int port) {
        #ifdef _WIN32
        WSADATA wsaData;
        if (WSAStartup(MAKEWORD(2, 2), &wsaData) != 0) {
            std::cerr << "WSAStartup failed.\n";
            return;
        }
        #endif

        listen_socket_ = socket(AF_INET, SOCK_STREAM, IPPROTO_TCP);
        if (listen_socket_ == INVALID_SOCKET) {
            std::cerr << "Socket creation failed.\n";
            return;
        }

        sockaddr_in server_addr;
        server_addr.sin_family = AF_INET;
        server_addr.sin_addr.s_addr = INADDR_ANY;
        server_addr.sin_port = htons(port);

        if (bind(listen_socket_, (struct sockaddr*)&server_addr, sizeof(server_addr)) == SOCKET_ERROR) {
            std::cerr << "Bind failed.\n";
            close_socket(listen_socket_);
            return;
        }

        if (listen(listen_socket_, SOMAXCONN) == SOCKET_ERROR) {
            std::cerr << "Listen failed.\n";
            close_socket(listen_socket_);
            return;
        }

        std::cout << "Server started on port " << port << std::endl;
        is_running_ = true;
        server_thread_ = std::thread(&TcpServer::accept_loop, this);
    }

    // Send data to a client
    void send_to_client(ClientSocket client_socket, const char* data, size_t length) {
        send(client_socket, data, length, 0);
    }

    // Stop the server
    void stop() {
        is_running_ = false;
        close_socket(listen_socket_);
        if (server_thread_.joinable()) {
            server_thread_.join();
        }
        #ifdef _WIN32
        WSACleanup();
        #endif
    }

private:
    SOCKET listen_socket_ = INVALID_SOCKET;
    std::thread server_thread_;
    bool is_running_ = false;

    void accept_loop() {
        while (is_running_) {
            ClientSocket client_socket = accept(listen_socket_, NULL, NULL);
            if (client_socket == INVALID_SOCKET) {
                if (is_running_) std::cerr << "Accept failed.\n";
                break;
            }
            if (on_connect) {
                on_connect(client_socket);
            }
            // Create a new thread to handle this client
            std::thread(&TcpServer::client_handler, this, client_socket).detach();
        }
    }

    void client_handler(ClientSocket client_socket) {
        char buffer[4096];
        int bytes_received;
        while ((bytes_received = recv(client_socket, buffer, sizeof(buffer), 0)) > 0) {
            if (on_message) {
                on_message(client_socket, buffer, bytes_received);
            }
        }

        if (on_disconnect) {
            on_disconnect(client_socket);
        }
        close_socket(client_socket);
    }
    
    void close_socket(SOCKET s) {
        #ifdef _WIN32
        closesocket(s);
        #else
        close(s);
        #endif
    }
};