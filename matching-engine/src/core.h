#pragma once

#include <vector>
#include "types.h"
#include "wire_protocol.h"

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

    std::vector<EngineEvent> add_order(Price price, Quantity quantity, Side side);
    std::vector<EngineEvent> cancel_order(OrderId order_id);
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