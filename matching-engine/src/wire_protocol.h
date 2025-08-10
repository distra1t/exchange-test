#pragma once

#include "types.h" // Basic shared types
#include <vector>

// --- Command (Client -> Engine) ---

enum class CommandType : uint8_t {
    NewOrder = 1,
    CancelOrder = 2
};

// This ensures our struct is packed tightly, with no padding.
// This is CRUCIAL for binary compatibility between systems.
#pragma pack(push, 1)
struct Command {
    CommandType type;
    OrderId order_id;
    Side side;
    Price price;
    Quantity quantity;
};
#pragma pack(pop)


// --- Event (Engine -> Client) ---

enum class EventType : uint8_t {
    Trade = 1,
    OrderBookUpdate = 2 // A single price level has changed
};

#pragma pack(push, 1)
struct TradeEvent {
    Price price;
    Quantity quantity;
    Side side; // aggressor side
    // We can add maker/taker IDs later if needed
};

struct OrderBookUpdateEvent {
    Price price;
    Quantity quantity; // The new total quantity at this level
    Side side;
};

// A "tagged union" is a very efficient way to send different
// event types over the same stream.
struct EngineEvent {
    EventType type;
    union {
        TradeEvent trade;
        OrderBookUpdateEvent update;
    } data;
};
#pragma pack(pop)