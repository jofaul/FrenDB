package com.github.frendb

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform