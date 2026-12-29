package com.example.platform

import android.net.Uri
import android.view.accessibility.AccessibilityNodeInfo
import java.net.IDN
import java.util.Locale

/**
 * Rule governing whether a blocked domain entry matches only the exact host
 * or also its subdomains (e.g., `m.example.com`, `sub.example.com`).
 */
enum class DomainMatchMode(val storageValue: String, val labelAr: String) {
    INCLUDE_SUBDOMAINS("INCLUDE_SUBDOMAINS", "يشمل النطاقات الفرعية"),
    EXACT_ONLY("EXACT_ONLY", "النطاق المحدد فقط");

    companion object {
        fun fromStorage(value: String?): DomainMatchMode =
            entries.firstOrNull { it.storageValue.equals(value, ignoreCase = true) }
                ?: INCLUDE_SUBDOMAINS
    }
}

sealed class DomainValidationResult {
    data class Valid(
        val normalizedDomain: String,
        val displayDomain: String
    ) : DomainValidationResult()

    data class Invalid(val errorMessageAr: String) : DomainValidationResult()
}

data class BlockedDomainRule(
    val normalizedDomain: String,
    val includeSubdomains: Boolean = true,
    val isEnabled: Boolean = true
)

data class BrowserUrlBarSpec(
    val packageName: String,
    val displayNameAr: String,
    val viewIdResourceNames: List<String>,
    val supportsAddressBarInspection: Boolean = true
)

/**
 * Pure, offline domain normalization, validation, subdomain matching, and
 * scoped browser URL-bar inspection engine for Sakinah website blocking.
 *
 * Privacy guarantee: only inspects known browser address-bar view IDs
 * when an active locking session has blocked domains configured.
 */
object DomainBlockingEngine {

    /**
     * Known Android browser packages and their address-bar resource IDs.
     * Browsers that obfuscate/suppress view IDs or run in WebView/incognito
     * custom engines may have partial or delayed detection — documented honestly in UI.
     */
    val KNOWN_BROWSERS: List<BrowserUrlBarSpec> = listOf(
        BrowserUrlBarSpec(
            packageName = "com.android.chrome",
            displayNameAr = "Google Chrome",
            viewIdResourceNames = listOf(
                "com.android.chrome:id/url_bar",
                "com.android.chrome:id/search_box_text"
            )
        ),
        BrowserUrlBarSpec(
            packageName = "com.chrome.beta",
            displayNameAr = "Chrome Beta",
            viewIdResourceNames = listOf("com.chrome.beta:id/url_bar")
        ),
        BrowserUrlBarSpec(
            packageName = "com.chrome.dev",
            displayNameAr = "Chrome Dev",
            viewIdResourceNames = listOf("com.chrome.dev:id/url_bar")
        ),
        BrowserUrlBarSpec(
            packageName = "org.chromium.chrome",
            displayNameAr = "Chromium",
            viewIdResourceNames = listOf("org.chromium.chrome:id/url_bar")
        ),
        BrowserUrlBarSpec(
            packageName = "com.brave.browser",
            displayNameAr = "Brave",
            viewIdResourceNames = listOf("com.brave.browser:id/url_bar")
        ),
        BrowserUrlBarSpec(
            packageName = "com.microsoft.emmx",
            displayNameAr = "Microsoft Edge",
            viewIdResourceNames = listOf("com.microsoft.emmx:id/url_bar")
        ),
        BrowserUrlBarSpec(
            packageName = "org.mozilla.firefox",
            displayNameAr = "Firefox",
            viewIdResourceNames = listOf(
                "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
                "org.mozilla.firefox:id/url_bar_title"
            )
        ),
        BrowserUrlBarSpec(
            packageName = "org.mozilla.firefox_beta",
            displayNameAr = "Firefox Beta",
            viewIdResourceNames = listOf(
                "org.mozilla.firefox_beta:id/mozac_browser_toolbar_url_view",
                "org.mozilla.firefox_beta:id/url_bar_title"
            )
        ),
        BrowserUrlBarSpec(
            packageName = "com.sec.android.app.sbrowser",
            displayNameAr = "Samsung Internet",
            viewIdResourceNames = listOf("com.sec.android.app.sbrowser:id/location_bar_edit_text")
        ),
        BrowserUrlBarSpec(
            packageName = "com.opera.browser",
            displayNameAr = "Opera",
            viewIdResourceNames = listOf("com.opera.browser:id/url_field")
        ),
        BrowserUrlBarSpec(
            packageName = "com.opera.mini.native",
            displayNameAr = "Opera Mini",
            viewIdResourceNames = listOf("com.opera.mini.native:id/url_field")
        ),
        BrowserUrlBarSpec(
            packageName = "com.duckduckgo.mobile.android",
            displayNameAr = "DuckDuckGo",
            viewIdResourceNames = listOf("com.duckduckgo.mobile.android:id/omnibarTextInput")
        ),
        BrowserUrlBarSpec(
            packageName = "com.vivaldi.browser",
            displayNameAr = "Vivaldi",
            viewIdResourceNames = listOf("com.vivaldi.browser:id/url_bar")
        ),
        BrowserUrlBarSpec(
            packageName = "com.kiwibrowser.browser",
            displayNameAr = "Kiwi Browser",
            viewIdResourceNames = listOf("com.kiwibrowser.browser:id/url_bar")
        ),
        BrowserUrlBarSpec(
            packageName = "com.yandex.browser",
            displayNameAr = "Yandex Browser",
            viewIdResourceNames = listOf(
                "com.yandex.browser:id/bro_omnibar_address_title_text",
                "com.yandex.browser:id/bro_omnibar_address_edit_text"
            )
        ),
        BrowserUrlBarSpec(
            packageName = "com.ecosia.android",
            displayNameAr = "Ecosia",
            viewIdResourceNames = listOf("com.ecosia.android:id/url_bar")
        )
    )

    private val browserSpecByPackage: Map<String, BrowserUrlBarSpec> =
        KNOWN_BROWSERS.associateBy { it.packageName }

    private val ipv4Regex = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")
    private val hostLabelRegex = Regex("^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$")
    private val schemeRegex = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")
    private val forbiddenInternalSchemes = listOf("about:", "chrome:", "edge:", "file:", "content:", "javascript:", "data:")

    fun isKnownBrowser(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        return browserSpecByPackage.containsKey(packageName)
    }

    fun getBrowserSpec(packageName: String?): BrowserUrlBarSpec? {
        if (packageName.isNullOrBlank()) return null
        return browserSpecByPackage[packageName]
    }

    /**
     * Validates and normalizes user-entered website addresses into a canonical
     * lowercase ASCII/punycode domain (without scheme, `www.`, port, path, query, or fragment).
     */
    fun validateAndNormalize(rawInput: String): DomainValidationResult {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return DomainValidationResult.Invalid("يرجى إدخال عنوان الموقع الإلكتروني أو النطاق.")
        }

        val lowerRaw = trimmed.lowercase(Locale.ROOT)
        if (forbiddenInternalSchemes.any { lowerRaw.startsWith(it) }) {
            return DomainValidationResult.Invalid("لا يمكن حظر روابط النظام الداخلية.")
        }
        if (trimmed.any { it.isWhitespace() }) {
            return DomainValidationResult.Invalid("يجب ألا يحتوي النطاق على مسافات.")
        }

        val candidate = extractHostCandidate(trimmed)
        if (candidate.isNullOrBlank()) {
            return DomainValidationResult.Invalid("تعذر قراءة النطاق. أدخل مثالاً مثل example.com.")
        }

        // Remove leading/trailing dots and optional "www." prefix so rules are consistent
        var host = candidate
            .trim()
            .trimEnd('.')
            .lowercase(Locale.ROOT)

        while (host.startsWith("www.") && host.length > 4) {
            val withoutWww = host.removePrefix("www.")
            // Avoid stripping "www.com" into "com"
            if (withoutWww.contains('.')) {
                host = withoutWww
            } else {
                break
            }
        }

        if (host.startsWith(".") || host.contains("..")) {
            return DomainValidationResult.Invalid("صيغة النطاق غير صالحة (نقاط متتالية أو بداية بنقطة).")
        }

        if (host.contains('*')) {
            return DomainValidationResult.Invalid("لا تستخدم الرمز *؛ أدخل النطاق الرئيسي مثل example.com واختر شمول النطاقات الفرعية.")
        }

        // Convert internationalized domain names (e.g., Arabic IDNs) safely via ASCII punycode
        val asciiHost = try {
            IDN.toASCII(host, IDN.ALLOW_UNASSIGNED).lowercase(Locale.ROOT)
        } catch (_: Exception) {
            return DomainValidationResult.Invalid("صيغة النطاق غير صالحة.")
        }

        if (asciiHost.length > 253) {
            return DomainValidationResult.Invalid("اسم النطاق طويل جداً.")
        }

        if (isValidIpv4(asciiHost)) {
            return DomainValidationResult.Invalid("يرجى إدخال اسم نطاق موقع وليس عنوان IP رقمي.")
        }

        if (!asciiHost.contains('.')) {
            return DomainValidationResult.Invalid("يجب أن يتضمن النطاق امتداداً مثل .com أو .net أو .org.")
        }

        val labels = asciiHost.split('.')
        if (labels.any { it.isEmpty() || it.length > 63 || !hostLabelRegex.matches(it) }) {
            return DomainValidationResult.Invalid("يحتوي النطاق على أحرف غير مسموح بها.")
        }

        val tld = labels.last()
        if (tld.length < 2 || tld.all { it.isDigit() }) {
            return DomainValidationResult.Invalid("امتداد النطاق غير صالح.")
        }

        val display = try {
            IDN.toUnicode(asciiHost)
        } catch (_: Exception) {
            asciiHost
        }

        return DomainValidationResult.Valid(
            normalizedDomain = asciiHost,
            displayDomain = display
        )
    }

    /**
     * Extracts a normalized host from a browser address-bar string if it actually
     * represents a navigable host/URL. Returns null for empty strings, plain search
     * queries with spaces, or internal browser schemes.
     */
    fun extractHostFromAddressBar(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null
        val trimmed = rawText.trim()
        // Plain search queries (with spaces and no scheme) are not URLs
        if (trimmed.contains(' ') && !schemeRegex.containsMatchIn(trimmed)) return null
        val lower = trimmed.lowercase(Locale.ROOT)
        if (forbiddenInternalSchemes.any { lower.startsWith(it) }) return null

        val result = validateAndNormalize(trimmed)
        return (result as? DomainValidationResult.Valid)?.normalizedDomain
    }

    /**
     * Extracts candidate URL/host strings strictly from the known address-bar view IDs
     * of a supported browser package. Returns null if not a known browser or no URL found.
     */
    fun extractBrowserHostFromRoot(
        packageName: String?,
        rootNode: AccessibilityNodeInfo?
    ): String? {
        val spec = getBrowserSpec(packageName) ?: return null
        if (rootNode == null) return null

        for (viewId in spec.viewIdResourceNames) {
            val matches = try {
                rootNode.findAccessibilityNodeInfosByViewId(viewId)
            } catch (_: Exception) {
                emptyList()
            }
            for (node in matches) {
                try {
                    val text = node.text?.toString()
                    val host = extractHostFromAddressBar(text)
                    if (host != null) return host
                } finally {
                    @Suppress("DEPRECATION")
                    try {
                        node.recycle()
                    } catch (_: Exception) {
                    }
                }
            }
        }
        return null
    }

    /**
     * Checks whether [candidateHost] matches a single [rule].
     * - If `includeSubdomains == true`: matches `domain` and `*.domain` (boundary-safe;
     *   `notexample.com` will NEVER match `example.com`).
     * - If `includeSubdomains == false`: matches only exact `domain` (after `www.` normalization).
     */
    fun matchesRule(candidateHost: String, rule: BlockedDomainRule): Boolean {
        if (!rule.isEnabled) return false
        val normalizedCandidate = (validateAndNormalize(candidateHost) as? DomainValidationResult.Valid)
            ?.normalizedDomain ?: return false
        val normalizedRule = (validateAndNormalize(rule.normalizedDomain) as? DomainValidationResult.Valid)
            ?.normalizedDomain ?: return false

        if (normalizedCandidate == normalizedRule) return true
        if (rule.includeSubdomains && normalizedCandidate.endsWith(".$normalizedRule")) {
            return true
        }
        return false
    }

    /**
     * Returns the matching blocked domain rule string if [candidateHost] is blocked
     * by any active rule, or null otherwise.
     */
    fun findMatchingBlockedDomain(
        candidateHost: String?,
        rules: List<BlockedDomainRule>
    ): String? {
        if (candidateHost.isNullOrBlank() || rules.isEmpty()) return null
        val normalizedCandidate = (validateAndNormalize(candidateHost) as? DomainValidationResult.Valid)
            ?.normalizedDomain ?: return null

        for (rule in rules) {
            if (!rule.isEnabled) continue
            val normalizedRule = rule.normalizedDomain.trim().lowercase(Locale.ROOT)
            if (normalizedRule.isEmpty()) continue
            if (normalizedCandidate == normalizedRule) return normalizedRule
            if (rule.includeSubdomains && normalizedCandidate.endsWith(".$normalizedRule")) {
                return normalizedRule
            }
        }
        return null
    }

    fun parseCsv(csv: String?): List<String> {
        if (csv.isNullOrBlank()) return emptyList()
        return csv.split(',')
            .mapNotNull { token ->
                val cleaned = token.trim().lowercase(Locale.ROOT)
                cleaned.takeIf { it.isNotEmpty() }
            }
            .distinct()
    }

    fun toCsv(domains: Collection<String>): String =
        domains.map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(",")

    private fun extractHostCandidate(input: String): String? {
        val withScheme = if (schemeRegex.containsMatchIn(input)) input else "https://$input"
        // Use pure JVM parsing first (works in both Android runtime and Robolectric reliably)
        val afterScheme = withScheme.substringAfter("://")
        val authority = afterScheme
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .substringAfterLast('@') // strip userinfo@
        val hostPart = if (authority.startsWith("[")) {
            // IPv6 literal — reject gracefully
            return null
        } else {
            authority.substringBefore(':')
        }

        if (hostPart.isNotBlank()) return hostPart

        return try {
            Uri.parse(withScheme).host
        } catch (_: Exception) {
            null
        }
    }

    private fun isValidIpv4(host: String): Boolean {
        val match = ipv4Regex.matchEntire(host) ?: return false
        return match.groupValues.drop(1).all { part ->
            val num = part.toIntOrNull()
            num != null && num in 0..255
        }
    }
}
