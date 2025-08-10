cmake_minimum_required(VERSION 3.10)

project(MatchingEngine CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_executable(engine 
    src/main.cpp
    src/core.cpp
)

if (WIN32)
    target_link_libraries(engine ws2_32)
endif()