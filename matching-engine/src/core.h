#pragma once

#include <vector>
#include <array>
#include <cstdint>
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

// --- Arena-based Flat LOB constants ---
using PageId = uint32_t; // 0 is sentinel (no page)

constexpr size_t PAGE_SIZE = 1024;                  // number of price levels per page
constexpr size_t BITMAP_WORD_BITS = 64;             // 64-bit bitmap words
constexpr size_t BITMAP_WORDS = PAGE_SIZE / BITMAP_WORD_BITS;

// Define the max supported price (exclusive upper bound). Prices are in integer ticks [0, MAX_PRICE).
constexpr Price MAX_PRICE = 100000;                 // matches previous temporary capacity
constexpr size_t NUM_TOP_LEVEL_PAGES = static_cast<size_t>((MAX_PRICE + PAGE_SIZE - 1) / PAGE_SIZE);

struct PricePage {
    std::array<LevelInfo, PAGE_SIZE> levels{};                      // zero-initialized
    std::array<uint64_t, BITMAP_WORDS> active_levels_bitmap{};      // zero-initialized
};

class OrderBook {
public:
    OrderBook(size_t max_orders = 1000000);

    std::vector<EngineEvent> add_order(Price price, Quantity quantity, Side side);
    std::vector<EngineEvent> cancel_order(OrderId order_id);

    //private:
    OrderId get_new_order_id();
    void release_order_id(OrderId order_id);

    // --- Arena: Order Pool (already existed) ---
    std::vector<OrderNode> order_pool_;
    size_t order_pool_size_;
    OrderId freelist_head_;

    // --- Arena: Page Pool ---
    std::vector<PricePage> page_pool_;
    size_t page_pool_size_;
    PageId page_freelist_head_;

    // --- Top-level indices (directory mapping price range -> PageId) ---
    std::vector<PageId> top_level_bids_;
    std::vector<PageId> top_level_asks_;

    // --- Helpers ---
    static inline size_t price_to_page_index(Price price) { return static_cast<size_t>(price / PAGE_SIZE); }
    static inline size_t price_to_level_index(Price price) { return static_cast<size_t>(price % PAGE_SIZE); }

    static inline size_t level_to_bitmap_word(size_t level_idx) { return level_idx / BITMAP_WORD_BITS; }
    static inline uint64_t level_to_bitmap_mask(size_t level_idx) { return 1ULL << (level_idx % BITMAP_WORD_BITS); }

    static inline bool is_valid_price(Price price) { return price < MAX_PRICE; }

    PageId acquire_new_page();
    void release_page(PageId page_id);

    inline PricePage* page_by_id(PageId page_id) { return (page_id == 0 || page_id >= page_pool_size_) ? nullptr : &page_pool_[page_id]; }

    PageId ensure_page_allocated(std::vector<PageId>& top_index, size_t page_idx);

    inline bool page_is_empty(const PricePage& page) const {
        for (size_t w = 0; w < BITMAP_WORDS; ++w) {
            if (page.active_levels_bitmap[w] != 0) return false;
        }
        return true;
    }

    // Portable bit scan helpers
    static inline int ctz64(uint64_t v);
    static inline int clz64(uint64_t v);
};