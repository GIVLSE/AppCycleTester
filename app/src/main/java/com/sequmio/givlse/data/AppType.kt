package com.sequmio.givlse.data

/** Old listings and drafts deliberately keep the original Application behavior. */
enum class AppType(val label: String) {
    APPLICATION("Application"), GAME("Game");

    companion object {
        fun fromStored(value: String?) = if (value == GAME.name) GAME else APPLICATION
    }
}
