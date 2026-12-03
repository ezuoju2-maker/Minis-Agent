package com.openminis.app.config.fields

import com.openminis.app.config.ConfigError
import com.openminis.app.config.ConfigField
import com.openminis.app.config.ConfigRisk
import com.openminis.app.config.ConfigSchema
import com.openminis.app.config.ConfigValue
import com.openminis.app.config.collections.resolveEnvReference
import com.openminis.app.config.readable.ConfigReadable
import com.openminis.app.config.readable.ConfigReadableRenderer
import com.openminis.app.config.readable.ConfigValueFormatter
import com.openminis.app.config.readable.ReadableArg
import com.openminis.app.data.repository.EnvVarRepository
import com.openminis.app.network.NetworkHub
import com.openminis.app.network.NetworkRoute
import com.openminis.app.network.NetworkScope
import com.openminis.app.network.ProxyServer
import com.openminis.app.network.TailscaleNode
import com.openminis.app.network.TailscalePeer
import com.openminis.app.network.TailscaleStatus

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

internal object NetworkConfigTailscale {
    fun status(): TailscaleStatus {
        if (!NetworkHub.settings.value.nodeWanted || !TailscaleNode.nodeTouched) return TailscaleStatus()
        return runCatching { TailscaleStatus.parse(TailscaleNode.status()) }.getOrDefault(TailscaleStatus())
    }

    fun statusValue(wanted: Boolean, st: TailscaleStatus): ConfigValue {
        val state = when {
            !wanted -> "off"
            st.isLoggedIn -> "connected"
            st.needsLogin -> "needsLogin"
            st.running -> "connecting"
            else -> "starting"
        }
        val out = linkedMapOf<String, ConfigValue>(
            "state" to ConfigValue.Str(state),
            "tailnet" to ConfigValue.Str(st.tailnet),
            "ips" to ConfigValue.Arr(st.ips.map { ConfigValue.Str(it) }),
            "dnsName" to ConfigValue.Str(st.dnsName),
            "devices" to ConfigValue.Arr(
                st.peers.map { p ->
                    ConfigValue.Obj(
                        linkedMapOf(
                            "name" to ConfigValue.Str(p.displayName),
                            "dnsName" to ConfigValue.Str(p.dnsName),
                            "ips" to ConfigValue.Arr(p.ips.map { ConfigValue.Str(it) }),
                            "os" to ConfigValue.Str(p.os),
                            "online" to ConfigValue.Bool(p.online),
                            "exitNodeOption" to ConfigValue.Bool(p.exitNodeOption),
                            "exitNode" to ConfigValue.Bool(p.exitNode),
                        ),
                    )
                },
            ),
        )
        if (st.needsLogin) st.authURL?.let { out["loginURL"] = ConfigValue.Str(it) }
        st.error?.takeIf { it.isNotEmpty() }?.let { out["error"] = ConfigValue.Str(it) }
        return ConfigValue.Obj(out)
    }

    fun normalizeExitNode(v: ConfigValue, st: TailscaleStatus): ConfigValue {
        val s = (v as? ConfigValue.Str)?.value?.trim() ?: throw ConfigError.TypeMismatch("string")
        if (s.isEmpty() || s.equals("none", ignoreCase = true)) return ConfigValue.Str("")
        val match = st.peers.filter { it.exitNodeOption }.firstOrNull { p ->
            s in p.ips || p.displayName.equals(s, true) || p.hostName.equals(s, true) ||
                (p.dnsName.isNotEmpty() && p.dnsName.equals(s, true))
        }
        return ConfigValue.Str(match?.let(::ipv4) ?: s)
    }

    fun validateExitNode(v: ConfigValue, st: TailscaleStatus) {
        val ip = (v as? ConfigValue.Str)?.value ?: throw ConfigError.TypeMismatch("string")
        if (ip.isEmpty()) return
        if (!st.isLoggedIn) {
            throw ConfigError.InvalidValue(
                "Tailscale is not connected; an exit node can be chosen once it is (see network.tailscale.status)",
            )
        }
        val options = st.peers.filter { it.exitNodeOption }
        if (options.any { ipv4(it) == ip }) return
        throw ConfigError.InvalidValue(
            if (options.isEmpty()) "no device in this tailnet offers itself as an exit node"
            else "'$ip' is not an exit node; choose one of: " +
                options.joinToString(", ") { "${it.displayName} (${ipv4(it) ?: "?"})" } + ", or none",
        )
    }

    fun exitNodePhrase(v: ConfigValue): ReadableArg {
        val ip = (v as? ConfigValue.Str)?.value ?: return ConfigReadableRenderer.genericPhrase(v)
        if (ip.isEmpty()) return ReadableArg.Key("None")
        val peer = NetworkHub.tailscale.value.peers.firstOrNull { ip in it.ips }
        return ReadableArg.Text(peer?.let { "${it.displayName} ($ip)" } ?: ip)
    }

    private fun ipv4(p: TailscalePeer): String? = p.ips.firstOrNull { !it.contains(':') }
}
