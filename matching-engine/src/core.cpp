#include "wire_protocol.h"
#include "core.h"
#include <stdexcept>
#include <algorithm>
#include <limits>
#ifdef _MSC_VER
#include <intrin.h>
#endif

// --- Portable bit operations ---
int OrderBook::ctz64(uint64_t v) {
#if defined(_MSC_VER)
    unsigned long idx;
    if (_BitScanForward64(&idx, v)) return static_cast<int>(idx);
    return 64;
#else
    return v ? __builtin_ctzll(v) : 64;
#endif
}

int OrderBook::clz64(uint64_t v) {
#if defined(_MSC_VER)
    unsigned long idx;
    if (_BitScanReverse64(&idx, v)) return static_cast<int>(63 - idx);
    return 64;
#else
    return v ? __builtin_clzll(v) : 64;
#endif
}

OrderBook::OrderBook(size_t max_orders){
    // --- Order pool setup (unchanged logic) ---
    order_pool_size_ = max_orders + 1; // one extra for sentinel
    order_pool_.resize(order_pool_size_);

    // sentinel OrderNode is never used
    order_pool_[0] = {};

    // first available slot
    freelist_head_ = 1;

    for(OrderId i = 1; i < order_pool_size_ - 1; ++i){
        order_pool_[i].next_order_id = i + 1;
    }
    order_pool_[order_pool_size_ - 1].next_order_id = INVALID_ORDER_ID;

    // --- Page pool setup ---
    // Choose page pool size equal to number of possible top-level pages + 1 for sentinel; can be tuned
    page_pool_size_ = static_cast<size_t>(NUM_TOP_LEVEL_PAGES + 1);
    page_pool_.resize(page_pool_size_);

    // Initialize page freelist: 0 is sentinel (unused). Free pages are [1..page_pool_size_-1]
    page_freelist_head_ = (page_pool_size_ > 1) ? 1 : 0;
    for (PageId i = 1; i < page_pool_size_ - 1; ++i) {
        // Abuse levels[0].head_order_id as next pointer for page freelist to avoid extra storage
        page_pool_[i].levels[0].head_order_id = static_cast<OrderId>(i + 1);
    }
    if (page_pool_size_ > 1) {
        page_pool_[page_pool_size_ - 1].levels[0].head_order_id = INVALID_ORDER_ID;
    }

    // --- Top-level indices ---
    top_level_bids_.assign(NUM_TOP_LEVEL_PAGES, static_cast<PageId>(0));
    top_level_asks_.assign(NUM_TOP_LEVEL_PAGES, static_cast<PageId>(0));
}

OrderId OrderBook::get_new_order_id(){
    if(freelist_head_ == INVALID_ORDER_ID){
        throw std::runtime_error("Order pool is full. Cannot create new order.");
    }

    OrderId new_id = freelist_head_;
    // new head is the next free slot
    freelist_head_ = order_pool_[new_id].next_order_id;
    return new_id;
}

void OrderBook::release_order_id(OrderId order_id){
    order_pool_[order_id].next_order_id = freelist_head_;
    freelist_head_ = order_id;
}

PageId OrderBook::acquire_new_page() {
    if (page_freelist_head_ == 0 || page_freelist_head_ >= page_pool_size_) {
        throw std::runtime_error("Page pool is full. Cannot acquire new page.");
    }
    PageId id = page_freelist_head_;
    // Next free stored in levels[0].head_order_id
    page_freelist_head_ = static_cast<PageId>(page_pool_[id].levels[0].head_order_id);

    // Clear page content
    PricePage& page = page_pool_[id];
    for (size_t i = 0; i < PAGE_SIZE; ++i) {
        page.levels[i].total_volume = 0;
        page.levels[i].head_order_id = INVALID_ORDER_ID;
        page.levels[i].tail_order_id = INVALID_ORDER_ID;
    }
    for (size_t w = 0; w < BITMAP_WORDS; ++w) {
        page.active_levels_bitmap[w] = 0ULL;
    }

    return id;
}

void OrderBook::release_page(PageId page_id) {
    if (page_id == 0 || page_id >= page_pool_size_) return;
    // Push back to freelist using levels[0].head_order_id as next pointer
    page_pool_[page_id].levels[0].head_order_id = static_cast<OrderId>(page_freelist_head_);
    page_freelist_head_ = page_id;
}

PageId OrderBook::ensure_page_allocated(std::vector<PageId>& top_index, size_t page_idx) {
    PageId pid = top_index[page_idx];
    if (pid == 0) {
        pid = acquire_new_page();
        top_index[page_idx] = pid;
    }
    return pid;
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

    if(prev_id != INVALID_ORDER_ID){
        order_pool_[prev_id].next_order_id = next_id;
    }
    if(next_id != INVALID_ORDER_ID){
        order_pool_[next_id].prev_order_id = prev_id;
    }

    if (!is_valid_price(order.price)) {
        // Should not happen if we only create valid orders
        order.quantity = 0;
        release_order_id(order_id);
        return events;
    }

    const size_t page_idx = price_to_page_index(order.price);
    const size_t level_idx = price_to_level_index(order.price);

    std::vector<PageId>& top_index = (order.side == Side::Buy) ? top_level_bids_ : top_level_asks_;
    PageId pid = top_index[page_idx];
    if (pid == 0) {
        // No page; inconsistent, but just free the id
        order.quantity = 0;
        release_order_id(order_id);
        return events;
    }

    PricePage* page = page_by_id(pid);
    LevelInfo& level = page->levels[level_idx];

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

    if (level.total_volume == 0) {
        const size_t word = level_to_bitmap_word(level_idx);
        const uint64_t mask = level_to_bitmap_mask(level_idx);
        page->active_levels_bitmap[word] &= ~mask;

        // If page becomes empty, release it and clear top index
        if (page_is_empty(*page)) {
            top_index[page_idx] = 0;
            release_page(pid);
        }
    }

    order.quantity = 0; //mark inactive
    release_order_id(order_id);

    return events;
}

std::vector<EngineEvent> OrderBook::add_order(Price price, Quantity quantity, Side side) {
    std::vector<EngineEvent> events;
    if (!is_valid_price(price) || quantity == 0) {
        return events;
    }

    const Side opposite_side = (side == Side::Buy) ? Side::Sell : Side::Buy;

    // --- MATCHING PHASE ---
    if (side == Side::Buy) {
        bool abort_matching = false;
        for (size_t pi = 0; pi < top_level_asks_.size() && quantity > 0; ++pi) {
            if (abort_matching) break;
            PageId pid = top_level_asks_[pi];
            if (pid == 0) continue;
            PricePage* page = page_by_id(pid);

            bool page_released = false;
            for (size_t w = 0; w < BITMAP_WORDS && quantity > 0; ++w) {
                if (page_released || abort_matching) break;
                uint64_t word_bits = page->active_levels_bitmap[w];
                while (word_bits && quantity > 0) {
                    int bit_offset = ctz64(word_bits);
                    const size_t level_offset = static_cast<size_t>(w * BITMAP_WORD_BITS + bit_offset);
                    const Price level_price = static_cast<Price>(pi * PAGE_SIZE + level_offset);

                    if (price < level_price) {
                        abort_matching = true; // We found first non-marketable level; stop scanning further
                        break;
                    }

                    LevelInfo& level = page->levels[level_offset];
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

                    if (level.total_volume == 0) {
                        const size_t word_index = level_to_bitmap_word(level_offset);
                        const uint64_t mask = level_to_bitmap_mask(level_offset);
                        page->active_levels_bitmap[word_index] &= ~mask;
                        // If page empty, clear top-level and release page
                        if (page_is_empty(*page)) {
                            top_level_asks_[pi] = 0;
                            release_page(pid);
                            page_released = true;
                            break; // stop using this page
                        }
                    }

                    // clear the bit we just processed
                    word_bits &= ~(1ULL << bit_offset);
                }
            }
        }
    } else { // Sell: match against bids from high to low
        bool abort_matching = false;
        for (size_t pi = top_level_bids_.size(); pi-- > 0 && quantity > 0; ) {
            if (abort_matching) break;
            PageId pid = top_level_bids_[pi];
            if (pid == 0) continue;
            PricePage* page = page_by_id(pid);

            bool page_released = false;
            for (size_t w = BITMAP_WORDS; w-- > 0 && quantity > 0; ) {
                if (page_released || abort_matching) break;
                uint64_t word_bits = page->active_levels_bitmap[w];
                while (word_bits && quantity > 0) {
                    // Find highest set bit in the word
                    int leading = clz64(word_bits);
                    int bit_index = 63 - leading; // 0..63
                    const size_t level_offset = static_cast<size_t>(w * BITMAP_WORD_BITS + bit_index);
                    const Price level_price = static_cast<Price>(pi * PAGE_SIZE + level_offset);

                    if (price > level_price) {
                        abort_matching = true;
                        break;
                    }

                    LevelInfo& level = page->levels[level_offset];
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

                    if (level.total_volume == 0) {
                        const size_t word_index = level_to_bitmap_word(level_offset);
                        const uint64_t mask = level_to_bitmap_mask(level_offset);
                        page->active_levels_bitmap[word_index] &= ~mask;
                        if (page_is_empty(*page)) {
                            top_level_bids_[pi] = 0;
                            release_page(pid);
                            page_released = true;
                            break;
                        }
                    }

                    // clear the highest set bit processed
                    word_bits &= ~(1ULL << bit_index);
                }
            }
        }
    }

    // --- POSTING PHASE ---
    if (quantity > 0) {
        const OrderId new_order_id = get_new_order_id();
        OrderNode& order = order_pool_[new_order_id];

        order.order_id = new_order_id;
        order.price = price;
        order.quantity = quantity;
        order.side = side;
        order.next_order_id = INVALID_ORDER_ID;
        order.prev_order_id = INVALID_ORDER_ID;

        const size_t page_idx = price_to_page_index(price);
        const size_t level_idx = price_to_level_index(price);

        std::vector<PageId>& top_index = (side == Side::Buy) ? top_level_bids_ : top_level_asks_;
        PageId pid = ensure_page_allocated(top_index, page_idx);
        PricePage* page = page_by_id(pid);
        LevelInfo& level = page->levels[level_idx];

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

        // Mark level active in bitmap
        const size_t word = level_to_bitmap_word(level_idx);
        const uint64_t mask = level_to_bitmap_mask(level_idx);
        page->active_levels_bitmap[word] |= mask;

        {
            EngineEvent postUpdate{};
            postUpdate.type = EventType::OrderBookUpdate;
            postUpdate.data.update.price = price;
            postUpdate.data.update.quantity = level.total_volume;
            postUpdate.data.update.side = side;
            events.push_back(postUpdate);
        }
    }

    return events; // Any remaining events
}