#include "core.h"
#include <iostream>
#include <cassert>

//llm generated test
int main() {
    OrderBook book(10); // A small book for testing

    std::cout << "Creating a BUY order at price 100 for quantity 10..." << std::endl;
    // For now, let's just pretend add_order exists and returns an ID.
    // We will implement it next.
    // OrderId id1 = book.add_order(100, 10, Side::Buy);
    
    // For now, let's manually get an ID and manipulate the state to test cancel.
    OrderId id1 = book.get_new_order_id();
    assert(id1 == 1); // We should get the first available ID.
    std::cout << "Got new order ID: " << id1 << std::endl;

    // Manually place it in the book to test cancel
    OrderNode& node1 = book.order_pool_[id1];
    node1.order_id = id1;
    node1.price = 100;
    node1.quantity = 10;
    node1.side = Side::Buy;
    node1.next_order_id = INVALID_ORDER_ID;
    node1.prev_order_id = INVALID_ORDER_ID;

    LevelInfo& level100 = book.bids_[100];
    level100.head_order_id = id1;
    level100.tail_order_id = id1;
    level100.total_volume = 10;
    
    std::cout << "Book state before cancel:" << std::endl;
    std::cout << "  Level 100 Volume: " << book.bids_[100].total_volume << std::endl;
    std::cout << "  Level 100 Head ID: " << book.bids_[100].head_order_id << std::endl;
    
    std::cout << "\nCanceling order " << id1 << "..." << std::endl;
    book.cancel_order(id1);

    std::cout << "\nBook state after cancel:" << std::endl;
    std::cout << "  Level 100 Volume: " << book.bids_[100].total_volume << std::endl;
    assert(book.bids_[100].total_volume == 0);
    std::cout << "  Level 100 Head ID: " << book.bids_[100].head_order_id << std::endl;
    assert(book.bids_[100].head_order_id == INVALID_ORDER_ID);

    std::cout << "\nAttempting to get a new order ID..." << std::endl;
    OrderId id2 = book.get_new_order_id();
    std::cout << "Got new order ID: " << id2 << std::endl;
    assert(id2 == id1); // Should reuse the memory from the canceled order
    std::cout << "Success! The freelist correctly recycled the Order ID." << std::endl;

    return 0;
}