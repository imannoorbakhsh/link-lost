package dev.linklost

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform
