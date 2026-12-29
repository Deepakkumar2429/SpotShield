cmake_minimum_required(VERSION 3.22.1)
project("spotshield_native")

add_library(spotshield_native SHARED
    spotshield_native.cpp)

find_library(log-lib log)

target_link_libraries(spotshield_native
    ${log-lib})
