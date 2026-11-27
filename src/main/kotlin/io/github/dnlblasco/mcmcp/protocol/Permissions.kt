package io.github.dnlblasco.mcmcp.protocol

/** Groups of tools that the player can switch off. Observing the game is always allowed. */
enum class Category(val id: String, val tools: Set<String>) {
    OBSERVE(
        "observe",
        setOf(
            "status", "player_get", "inventory_get", "world_look", "find_blocks", "map", "panorama", "screenshot",
            "logs_read", "chat_read", "screen_get", "settings_list", "settings_get", "keybinds_list", "server_list",
            "world_list", "release_all",
        ),
    ),
    PLAY("play", setOf("move", "look", "look_at", "click", "hotbar_select", "key_press", "goto", "slot_click")),
    MENUS("menus", setOf("screen_click", "screen_type", "screen_scroll", "screen_close")),
    CHAT("chat", setOf("chat_send")),
    COMMANDS("commands", setOf("command_run")),
    WORLDS("worlds", setOf("server_connect", "server_disconnect", "world_open")),
    SETTINGS("settings", setOf("settings_set", "keybinds_set")),
    SCRIPTS("scripts", setOf("script_run", "script_save", "script_list", "script_delete")),
    BUILD("build", setOf("build_apply", "build_history", "build_components", "build_protect", "build_view", "build_query", "build_check", "build_schematic", "build_guide"));

    companion object {
        fun of(tool: String): Category? = entries.find { tool in it.tools }
    }
}

class Permissions(val disabledCategories: Set<String> = emptySet(), val disabledTools: Set<String> = emptySet()) {
    fun allows(category: Category) = category == Category.OBSERVE || category.id !in disabledCategories

    /** Why [tool] cannot be called, or null if it can. */
    fun denial(tool: String): String? {
        // A tool nobody classified is treated as disabled rather than silently allowed.
        val category = Category.of(tool) ?: return "The tool '$tool' has no permission category."
        return when {
            !allows(category) ->
                "The player has disabled the '${category.id}' permission in the McMCP settings, so '$tool' cannot be used. " +
                    "Do not work around it with other tools; tell the player if you need it."
            tool in disabledTools && tool != "release_all" ->
                "The player has disabled the tool '$tool' in the McMCP settings. Do not work around it with other tools; tell the player if you need it."
            else -> null
        }
    }
}
