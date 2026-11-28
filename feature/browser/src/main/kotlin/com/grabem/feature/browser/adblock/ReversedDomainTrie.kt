package com.grabem.feature.browser.adblock

import com.grabem.core.domain.adblock.AdBlockCategory
import java.util.Locale

/**
 * Memory-efficient reversed-DNS-label Trie (`net -> doubleclick -> pubads`).
 * Matches exact domains and all subdomains in O(label_count) time with zero regex overhead.
 */
class ReversedDomainTrie {

    private class Node {
        var children: HashMap<String, Node>? = null
        var category: AdBlockCategory? = null
    }

    private val root = Node()
    private var ruleCount: Int = 0

    val size: Int get() = ruleCount

    fun insert(rawDomain: String, category: AdBlockCategory) {
        val domain = rawDomain.trim()
            .lowercase(Locale.US)
            .removePrefix(".")
            .removeSuffix(".")
        if (domain.isBlank() || domain.startsWith("#")) return

        val labels = domain.split('.')
        var current = root
        for (i in labels.lastIndex downTo 0) {
            val label = labels[i]
            if (label.isEmpty()) continue
            val map = current.children ?: HashMap<String, Node>(2).also { current.children = it }
            current = map.getOrPut(label) { Node() }
        }
        if (current.category == null) {
            ruleCount++
        }
        // Prefer AD/POPUP over TRACKER if a domain appears in multiple lists
        if (current.category == null || current.category == AdBlockCategory.TRACKER) {
            current.category = category
        }
    }

    /**
     * Returns the matched [AdBlockCategory] if [host] or any parent domain of [host] is in the trie.
     */
    fun match(host: String): AdBlockCategory? {
        if (host.isBlank()) return null
        val normalized = host.trim().lowercase(Locale.US).trim('.')
        if (normalized.isEmpty()) return null

        var current = root
        var end = normalized.length
        while (end > 0) {
            val dot = normalized.lastIndexOf('.', end - 1)
            val label = normalized.substring(dot + 1, end)
            val next = current.children?.get(label) ?: return null
            if (next.category != null) {
                return next.category
            }
            current = next
            end = dot
        }
        return current.category
    }
}
