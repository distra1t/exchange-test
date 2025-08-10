#pragma once

#include <cstdint>
#include <vector>

using OrderId = uint32_t;
constexpr OrderId INVALID_ORDER_ID = 0; //sentinel

using Price = uint64_t;
using Quantity = uint64_t;

enum class Side {
    Buy, 
    Sell
};

struct OrderNode{
    OrderId order_id;
    Price price;
    Quantity quantity;
    Side side;

    OrderId next_order_id;
    OrderId prev_order_id;
};

struct LevelInfo {
    Quantity total_volume;

    OrderId head_order_id;
    OrderId tail_order_id;
};

class OrderBook {
public:
    OrderBook(size_t max_orders = 1000000);

    OrderId add_order(Price price, Quantity quantity, Side side);
    void cancel_order(OrderId order_id);
//private:
    OrderId get_new_order_id();
    void release_order_id(OrderId order_id);
    
    std::vector<LevelInfo> bids_;
    std::vector<LevelInfo> asks_;

    std::vector<OrderNode> order_pool_;
    size_t order_pool_size_;

    //head of singly-linked list for available slots in order_pool_
    OrderId freelist_head_;
};