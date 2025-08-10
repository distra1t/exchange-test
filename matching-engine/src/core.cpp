#include "core.h"
#include <stdexcept>

OrderBook::OrderBook(size_t max_orders){
    order_pool_size_ = max_orders + 1; //one extra for sentinel
    order_pool_.resize(order_pool_size_);
    
    //sentinel OrderNode is never used
    order_pool_[0] = {};

    //first available slot
    freelist_head_ = 1;

    for(OrderId i = 1; i < order_pool_size_ - 1; ++i){
        order_pool_[i].next_order_id = i + 1;
    }
    
    //last node points to the sentinel 
    order_pool_[order_pool_size_ - 1].next_order_id = INVALID_ORDER_ID;
    
    //temporary: preallocate fixed number of price levels
    bids_.resize(100000); //0.00 to 999.99
    asks_.resize(100000);
}

OrderId OrderBook::get_new_order_id(){
    if(freelist_head_ == INVALID_ORDER_ID){
        throw std::runtime_error("Order pool is full. Cannot create new order.");
    }
    
    OrderId new_id = freelist_head_;
    //new head is the next free slot
    freelist_head_ = order_pool_[new_id].next_order_id;
    return new_id;
}

void OrderBook::release_order_id(OrderId order_id){
    order_pool_[order_id].next_order_id = freelist_head_;
    freelist_head_ = order_id;
}

void OrderBook::cancel_order(OrderId order_id){
    if(order_id == INVALID_ORDER_ID || order_id >= order_pool_size_){
        return; //invalid id
    }
    
    OrderNode& order = order_pool_[order_id];
    if(order.quantity == 0){
        return;
    }
    
    const OrderId prev_id = order.prev_order_id;
    const OrderId next_id = order.next_order_id;

    //go to the prev node and get it to point to the cancelled order id
    if(prev_id != INVALID_ORDER_ID){
        order_pool_[prev_id].next_order_id = next_id;
    }
    //go to the next node
    if(next_id != INVALID_ORDER_ID){
        order_pool_[next_id].prev_order_id = prev_id;
    }
    
    LevelInfo& level = (order.side == Side::Buy) ? bids_[order.price] : asks_[order.price];
    level.total_volume -= order.quantity;
    if(level.head_order_id == order_id){
        level.head_order_id = next_id;
    }
    if(level.tail_order_id == order_id){
        level.tail_order_id = prev_id;
    }
    
    order.quantity = 0; //mark inactive
    release_order_id(order_id);
}
