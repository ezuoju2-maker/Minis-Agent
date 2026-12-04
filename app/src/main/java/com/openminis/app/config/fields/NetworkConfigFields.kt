package com.openminis.app.config.fields

import com.openminis.app.config.ConfigError
import com.openminis.app.config.ConfigField
import com.openminis.app.config.ConfigRisk
import com.openminis.app.config.ConfigSchema
import com.openminis.app.config.ConfigValue

import com.openminis.app.config.readable.ConfigReadable
import com.openminis.app.config.readable.ConfigReadableRenderer
import com.openminis.app.config.readable.ConfigValueFormatter
import com.openminis.app.config.readable.ReadableArg
import com.openminis.app.data.repository.EnvVarRepository
import com.openminis.app.network.NetworkHub
import com.openminis.app.network.NetworkRoute
import com.openminis.app.network.NetworkScope
import com.openminis.app.network.ProxyServer




internal object NetworkConfigFields {

    fun build(envVars: EnvVarRepository): List<ConfigField> = routing()

    private fun routing(): List<ConfigField> = listOf(
        ClosureField(
            path = "network.routingEnabled",
            displayName = "Network Routing",
            description = "Master switch of Settings › Network. false = everything connects directly, exactly as before the " +
                "Network settings existed (\"Restore Direct Connections\"); proxies and routes are paused but kept. " +
                "Takes effect at once.",
            valueSchema = ConfigSchema.Bool,
            risk = ConfigRisk.SENSITIVE,
            readable = ConfigReadable(ConfigValueFormatter.Bool()),
            reader = { ConfigValue.Bool(!NetworkHub.settings.value.forceDirect) },
            writer = { v -> if ((v as ConfigValue.Bool).value) NetworkHub.resume() else NetworkHub.restoreDirect() },
        ),
        ClosureField(
            path = "network.defaultRoute",
            displayName = "Default Route",
            description = "Route for every part of the app set to follow the default: direct or proxy:<id> " +
                "(a proxy's name is accepted too, see `minis-config get proxies`).",
            valueSchema = ConfigSchema.Str(maxLength = 128),
            risk = ConfigRisk.SENSITIVE,
            readable = ConfigReadable(ConfigValueFormatter.Custom(NetworkConfigRoute::phrase)),
            reader = { ConfigValue.Str(NetworkHub.settings.value.defaultRoute) },
            writer = { v -> NetworkHub.update { it.copy(defaultRoute = (v as ConfigValue.Str).value) } },
            normalizer = { NetworkConfigRoute.normalize(it, proxies()) },
            validator = { NetworkConfigRoute.validate(it, allowFollow = false, proxies()) },
        ),
    ) + NetworkScope.entries.map { scope ->
        ClosureField(
            path = "network.routes.${scope.tag}",
            displayName = scope.configDisplayName,
            description = "Route for ${scope.configWhat}: default (follow network.defaultRoute), direct, or " +
                "proxy:<id or name>.",
            valueSchema = ConfigSchema.Str(maxLength = 128),
            risk = ConfigRisk.SENSITIVE,
            readable = ConfigReadable(ConfigValueFormatter.Custom(NetworkConfigRoute::phrase)),
            reader = { ConfigValue.Str(NetworkHub.settings.value.route(scope).raw) },
            writer = { v -> NetworkHub.update { it.copy(scopes = it.scopes + (scope.tag to (v as ConfigValue.Str).value)) } },
            normalizer = { NetworkConfigRoute.normalize(it, proxies()) },
            validator = { NetworkConfigRoute.validate(it, allowFollow = true, proxies()) },
        )
    } + ReadOnlyField(
        path = "network.status",
        displayName = "Network status",
        description = "Read-only: whether the local entry (the SOCKS5 endpoint clients use) is listening, its port, " +
            "whether settings are being applied, and the last error shown on the Network page.",
        valueSchema = ConfigSchema.Json,
        reader = {
            val out = linkedMapOf<String, ConfigValue>(
                "routingEnabled" to ConfigValue.Bool(!NetworkHub.settings.value.forceDirect),
                "entryListening" to ConfigValue.Bool(NetworkHub.entryPort.value != null),
                "applying" to ConfigValue.Bool(NetworkHub.applying.value),
                "lastError" to (NetworkHub.lastError.value?.let { ConfigValue.Str(it) } ?: ConfigValue.Null),
            )
            NetworkHub.entryPort.value?.let { out["entryPort"] = ConfigValue.Int(it) }
            ConfigValue.Obj(out)
        },
    )

    private fun proxies(): List<ProxyServer> = NetworkHub.settings.value.proxies

    private val NetworkScope.configDisplayName: String
        get() = when (this) {
            NetworkScope.SHELL -> "Route for Shell"
            NetworkScope.BROWSER -> "Route for Browser"
            NetworkScope.MCP -> "Route for MCP"
            NetworkScope.BACKUP -> "Route for Backup"
        }

    private val NetworkScope.configWhat: String
        get() = when (this) {
            NetworkScope.SHELL -> "the sandbox shell (curl, git, pip, … via ALL_PROXY / HTTP(S)_PROXY; open shells pick a change up from their next command)"
            NetworkScope.BROWSER -> "the in-app browser, browser_use and web previews (needs a WebView with proxy override)"
            NetworkScope.MCP -> "MCP servers"
            NetworkScope.BACKUP -> "backups and mounted network folders (rclone)"
        }
}

internal object NetworkConfigRoute {
    fun normalize(v: ConfigValue, proxies: List<ProxyServer>): ConfigValue {
        val s = (v as? ConfigValue.Str)?.value?.trim() ?: throw ConfigError.TypeMismatch("string")
        when (s.lowercase()) {
            "default", "follow", "followdefault", "follow-default", "follow default" -> return ConfigValue.Str("default")
            "direct" -> return ConfigValue.Str("direct")
            "tailscale" -> return ConfigValue.Str("tailscale")
        }
        val ref = if (s.lowercase().startsWith("proxy:")) s.substring("proxy:".length) else s
        return proxyId(ref, proxies)?.let { ConfigValue.Str("proxy:$it") } ?: ConfigValue.Str(s)
    }

    fun validate(v: ConfigValue, allowFollow: Boolean, proxies: List<ProxyServer>) {
        val raw = (v as? ConfigValue.Str)?.value ?: throw ConfigError.TypeMismatch("string")
        if (raw == "direct" || raw == "tailscale" || (raw == "default" && allowFollow)) return
        if (raw.startsWith("proxy:") && proxies.any { "proxy:${it.id}" == raw }) return
        val options = listOfNotNull("default".takeIf { allowFollow }, "direct", "tailscale") +
            proxies.map { "proxy:${it.id} (${it.displayName})" }
        throw ConfigError.InvalidValue("unknown route '$raw'; use one of: ${options.joinToString(", ")}")
    }

    fun phrase(v: ConfigValue): ReadableArg {
        val raw = (v as? ConfigValue.Str)?.value ?: return ConfigReadableRenderer.genericPhrase(v)
        return when (val r = NetworkRoute.parse(raw)) {
            NetworkRoute.FollowDefault -> ReadableArg.Key("Follow Default")
            NetworkRoute.Direct -> ReadableArg.Key("Direct")
            NetworkRoute.Tailscale -> ReadableArg.Text("Tailscale")
            is NetworkRoute.Proxy -> ReadableArg.Text(
                NetworkHub.settings.value.proxies.firstOrNull { it.id == r.id }?.displayName ?: raw,
            )
        }
    }

    private fun proxyId(ref: String, proxies: List<ProxyServer>): String? {
        proxies.firstOrNull { it.id == ref }?.let { return it.id }
        val named = proxies.filter { it.displayName.equals(ref, ignoreCase = true) }
        return named.singleOrNull()?.id
    }
}

