#pragma once

#include <cstdint>

using OrderId = uint32_t;
constexpr OrderId INVALID_ORDER_ID = 0; // sentinel

using Price = uint64_t;
using Quantity = uint64_t;

enum class Side : uint8_t {
    Buy = 0,
    Sell = 1
}; 