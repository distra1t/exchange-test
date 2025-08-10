#include "core.h"
#include <iostream>
#include <cassert>

// The print_order_details helper from last step is assumed to be here.
void print_order_details(const OrderBook& book, OrderId id) {
    if (id == INVALID_ORDER_ID || id >= book.order_pool_.size()) {
        std::cout << "    Invalid Order ID" << std::endl; return;
    }
    const auto& order = book.order_pool_[id];
    std::cout << "    ID: " << order.order_id
              << ", Qty: " << order.quantity << ", Price: " << order.price
              << ", Prev: " << order.prev_order_id << ", Next: " << order.next_order_id << std::endl;
}

int main() {
    OrderBook book(100);

    std::cout << "--- Setting up the book ---" << std::endl;
    // Sell orders (Asks)
    OrderId ask1 = book.add_order(102, 5, Side::Sell);
    OrderId ask2 = book.add_order(101, 5, Side::Sell);
    OrderId ask3 = book.add_order(101, 5, Side::Sell); // Second order at 101

    // Buy orders (Bids)
    OrderId bid1 = book.add_order(99, 10, Side::Buy);
    OrderId bid2 = book.add_order(98, 5, Side::Buy);

    std::cout << "Best Ask (Price 101) Total Volume: " << book.asks_[101].total_volume << std::endl;
    assert(book.asks_[101].total_volume == 10);
    assert(book.asks_[101].head_order_id == ask2);
    assert(book.asks_[101].tail_order_id == ask3);

    std::cout << "\n--- Submitting a Taker BUY order ---" << std::endl;
    std::cout << "Submitting a BUY for 12 units @ price 102" << std::endl;
    OrderId taker_result_id = book.add_order(102, 12, Side::Buy);
    
    std::cout << "\n--- Book State After Taker Order ---" << std::endl;
    
    // Check level 101
    std::cout << "Best Ask (Price 101) State:" << std::endl;
    std::cout << "  Volume: " << book.asks_[101].total_volume << std::endl;
    assert(book.asks_[101].total_volume == 0);
    assert(book.asks_[101].head_order_id == INVALID_ORDER_ID);

    // Check level 102
    std::cout << "Ask Level 102 State:" << std::endl;
    std::cout << "  Volume: " << book.asks_[102].total_volume << std::endl;
    assert(book.asks_[102].total_volume == 3); // 5 - 2 = 3
    const auto& partial_fill_order = book.order_pool_[book.asks_[102].head_order_id];
    std::cout << "  Partially filled order details:" << std::endl;
    print_order_details(book, book.asks_[102].head_order_id);
    assert(partial_fill_order.quantity == 3);

    // Check the result of the taker order
    std::cout << "Taker Order Result ID: " << taker_result_id << std::endl;
    assert(taker_result_id == INVALID_ORDER_ID); // Order was fully filled

    std::cout << "\n--- Submitting another Taker BUY order that posts to book ---" << std::endl;
    std::cout << "Submitting a BUY for 5 units @ price 102" << std::endl;
    taker_result_id = book.add_order(102, 5, Side::Buy);
    assert(book.asks_[102].total_volume == 0); // Filled the rest of level 102
    assert(taker_result_id != INVALID_ORDER_ID); // Should have posted the remainder

    std::cout << "New resting BUY order details:" << std::endl;
    print_order_details(book, taker_result_id);
    assert(book.order_pool_[taker_result_id].quantity == 2); // 5 - 3 = 2
    assert(book.order_pool_[taker_result_id].price == 102);
    assert(book.bids_[102].total_volume == 2);
    
    std::cout << "\n\nAll Tests Passed! Core matching logic is complete." << std::endl;

    return 0;
}