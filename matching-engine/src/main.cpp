#include "core.h"
#include <iostream>
#include <cassert>

void print_order_details(const OrderBook& book, OrderId id) {
    if (id == INVALID_ORDER_ID || id >= book.order_pool_.size()) {
        std::cout << "  Invalid Order ID" << std::endl;
        return;
    }
    const auto& order = book.order_pool_[id];
    std::cout << "  ID: " << order.order_id
              << ", Qty: " << order.quantity
              << ", Price: " << order.price
              << ", Prev: " << order.prev_order_id
              << ", Next: " << order.next_order_id << std::endl;
}

int main() {
    OrderBook book(100);

    std::cout << "--- Testing Maker Path ---" << std::endl;
    std::cout << "Adding two BUY orders at price 100..." << std::endl;

    OrderId id1 = book.add_order(100, 10, Side::Buy);
    OrderId id2 = book.add_order(100, 5, Side::Buy);

    const auto& level100 = book.bids_[100];
    
    std::cout << "State of price level 100:" << std::endl;
    std::cout << "  Total Volume: " << level100.total_volume << std::endl;
    std::cout << "  Head Order ID: " << level100.head_order_id << std::endl;
    std::cout << "  Tail Order ID: " << level100.tail_order_id << std::endl;
    
    assert(level100.total_volume == 15);
    assert(level100.head_order_id == id1);
    assert(level100.tail_order_id == id2);

    std::cout << "\nDetails of orders in the queue:" << std::endl;
    std::cout << "Head order:" << std::endl;
    print_order_details(book, level100.head_order_id);
    assert(book.order_pool_[id1].next_order_id == id2);
    assert(book.order_pool_[id1].prev_order_id == INVALID_ORDER_ID);

    std::cout << "Tail order:" << std::endl;
    print_order_details(book, level100.tail_order_id);
    assert(book.order_pool_[id2].next_order_id == INVALID_ORDER_ID);
    assert(book.order_pool_[id2].prev_order_id == id1);

    std::cout << "\nTest Passed: Orders correctly form a queue." << std::endl;

    std::cout << "\n--- Testing Cancel Path ---" << std::endl;
    std::cout << "Canceling the head order (ID " << id1 << ")..." << std::endl;
    book.cancel_order(id1);

    const auto& level100_after_cancel = book.bids_[100];
    std::cout << "\nState of price level 100 after cancel:" << std::endl;
    std::cout << "  Total Volume: " << level100_after_cancel.total_volume << std::endl;
    std::cout << "  Head Order ID: " << level100_after_cancel.head_order_id << std::endl;
    std::cout << "  Tail Order ID: " << level100_after_cancel.tail_order_id << std::endl;
    
    assert(level100_after_cancel.total_volume == 5);
    assert(level100_after_cancel.head_order_id == id2);
    assert(level100_after_cancel.tail_order_id == id2);
    
    std::cout << "\nTest Passed: Cancel logic correctly updated the queue." << std::endl;
    
    return 0;
}