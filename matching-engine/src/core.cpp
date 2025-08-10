#include "wire_protocol.h"
#include "core.h"
#include <stdexcept>
#include <algorithm>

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

std::vector<EngineEvent> OrderBook::cancel_order(OrderId order_id){
    std::vector<EngineEvent> events;
    if(order_id == INVALID_ORDER_ID || order_id >= order_pool_size_){
        return events; //invalid id
    }
    
    OrderNode& order = order_pool_[order_id];
    if(order.quantity == 0){
        return events;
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
    
    // CREATE EVENT
    {
        EngineEvent obUpdate{};
        obUpdate.type = EventType::OrderBookUpdate;
        obUpdate.data.update.price = order.price;
        obUpdate.data.update.quantity = level.total_volume;
        obUpdate.data.update.side = order.side;
        events.push_back(obUpdate);
    }


    if(level.head_order_id == order_id){
        level.head_order_id = next_id;
    }
    if(level.tail_order_id == order_id){
        level.tail_order_id = prev_id;
    }
    
    order.quantity = 0; //mark inactive
    release_order_id(order_id);
    
    return events;
}

std::vector<EngineEvent> OrderBook::add_order(Price price, Quantity quantity, Side side) {
    std::vector<EngineEvent> events;
    const Side opposite_side = (side == Side::Buy) ? Side::Sell : Side::Buy;

    if (side == Side::Buy) {
        // --- MATCHING LOGIC FOR A BUY ORDER ---
        // A buy order matches against asks (sell orders).
        // Asks are sorted by price ascending (lowest price first).
        for (size_t i = 0; i < asks_.size(); ++i) {
            LevelInfo& level = asks_[i];
            const Price level_price = static_cast<Price>(i);

            if (quantity == 0) break; // Incoming order is fully filled.
            if (price < level_price) break; // Price is not good enough to match.
            if (level.head_order_id == INVALID_ORDER_ID) continue; // No orders at this level.

            OrderId current_order_id = level.head_order_id;
            while (current_order_id != INVALID_ORDER_ID && quantity > 0) {
                OrderNode& resting_order = order_pool_[current_order_id];
                const OrderId next_order_id = resting_order.next_order_id;

                const Quantity fill_quantity = std::min(quantity, resting_order.quantity);

                //emit "Trade" events here ---
                {
                    EngineEvent tradeEvent{};
                    tradeEvent.type = EventType::Trade;
                    tradeEvent.data.trade.price = resting_order.price;
                    tradeEvent.data.trade.quantity = fill_quantity;
                    tradeEvent.data.trade.side = side; // aggressor side
                    events.push_back(tradeEvent);
                }

                resting_order.quantity -= fill_quantity;
                level.total_volume -= fill_quantity;
                quantity -= fill_quantity;

                //update book liq
                {
                    EngineEvent levelUpdate{};
                    levelUpdate.type = EventType::OrderBookUpdate;
                    levelUpdate.data.update.price = resting_order.price;
                    levelUpdate.data.update.quantity = level.total_volume;
                    levelUpdate.data.update.side = opposite_side;
                    events.push_back(levelUpdate);
                }

                if (resting_order.quantity == 0) {
                    // Resting order is fully filled, remove it from the book.
                    if (resting_order.prev_order_id != INVALID_ORDER_ID) {
                        order_pool_[resting_order.prev_order_id].next_order_id = resting_order.next_order_id;
                    }
                    if (resting_order.next_order_id != INVALID_ORDER_ID) {
                        order_pool_[resting_order.next_order_id].prev_order_id = resting_order.prev_order_id;
                    }
                    if (level.head_order_id == current_order_id) {
                        level.head_order_id = resting_order.next_order_id;
                    }
                    if (level.tail_order_id == current_order_id) {
                        level.tail_order_id = resting_order.prev_order_id;
                    }
                    release_order_id(current_order_id);
                }
                current_order_id = next_order_id;
            }
        }
    } else { // side == Side::Sell
        for (size_t i = bids_.size(); i-- > 0; ) {
            LevelInfo& level = bids_[i];
            const Price level_price = static_cast<Price>(i);
            
            if (quantity == 0) break;
            if (price > level_price) break;
            if (level.head_order_id == INVALID_ORDER_ID) continue;

            OrderId current_order_id = level.head_order_id;
            while (current_order_id != INVALID_ORDER_ID && quantity > 0) {
                OrderNode& resting_order = order_pool_[current_order_id];
                const OrderId next_order_id = resting_order.next_order_id;
                const Quantity fill_quantity = std::min(quantity, resting_order.quantity);

                {
                    EngineEvent tradeEvent{};
                    tradeEvent.type = EventType::Trade;
                    tradeEvent.data.trade.price = resting_order.price;
                    tradeEvent.data.trade.quantity = fill_quantity;
                    tradeEvent.data.trade.side = side; // aggressor side
                    events.push_back(tradeEvent);
                }

                resting_order.quantity -= fill_quantity;
                level.total_volume -= fill_quantity;
                quantity -= fill_quantity;

                {
                    EngineEvent levelUpdate{};
                    levelUpdate.type = EventType::OrderBookUpdate;
                    levelUpdate.data.update.price = resting_order.price;
                    levelUpdate.data.update.quantity = level.total_volume;
                    levelUpdate.data.update.side = opposite_side;
                    events.push_back(levelUpdate);
                }

                if (resting_order.quantity == 0) {
                    if (resting_order.prev_order_id != INVALID_ORDER_ID) {
                        order_pool_[resting_order.prev_order_id].next_order_id = resting_order.next_order_id;
                    }
                    if (resting_order.next_order_id != INVALID_ORDER_ID) {
                        order_pool_[resting_order.next_order_id].prev_order_id = resting_order.prev_order_id;
                    }
                    if (level.head_order_id == current_order_id) {
                        level.head_order_id = resting_order.next_order_id;
                    }
                    if (level.tail_order_id == current_order_id) {
                        level.tail_order_id = resting_order.prev_order_id;
                    }
                    release_order_id(current_order_id);
                }
                current_order_id = next_order_id;
            }
        }
    }

    // --- POSTING PHASE ---
    // If any quantity remains, post it to the book as a new "maker" order.
    if (quantity > 0) {
        const OrderId new_order_id = get_new_order_id();
        OrderNode& order = order_pool_[new_order_id];

        order.order_id = new_order_id;
        order.price = price;
        order.quantity = quantity;
        order.side = side;
        order.next_order_id = INVALID_ORDER_ID;
        order.prev_order_id = INVALID_ORDER_ID;

        LevelInfo& level = (side == Side::Buy) ? bids_[price] : asks_[price];

        if (level.head_order_id == INVALID_ORDER_ID) {
            level.head_order_id = new_order_id;
            level.tail_order_id = new_order_id;
        } else {
            const OrderId old_tail_id = level.tail_order_id;
            order_pool_[old_tail_id].next_order_id = new_order_id;
            order.prev_order_id = old_tail_id;
            level.tail_order_id = new_order_id;
        }
        level.total_volume += quantity;

        {
            EngineEvent postUpdate{};
            postUpdate.type = EventType::OrderBookUpdate;
            postUpdate.data.update.price = price;
            postUpdate.data.update.quantity = level.total_volume;
            postUpdate.data.update.side = side;
            events.push_back(postUpdate);
        }
    }

    return events; //Order was fully filled, no new ID created.
}