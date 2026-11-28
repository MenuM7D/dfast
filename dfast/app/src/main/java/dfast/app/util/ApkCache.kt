package dfast.app.util

import java.io.File
import java.security.MessageDigest

/**
 * Pure rules for the downloaded update APK (no Android classes, unit tested):
 * reuse a finished file, resume a partial one, delete stale DFast APKs.
 * Only files named like our release assets ("DFast-*.apk" and "DFast-*.apk.part") are ever touched,
 * because the same folder also holds the APKs of other packages.
 */
object ApkCache {
    sealed class Plan {
        object UseCached : Plan()
        data class Resume(val from: Long) : Plan()
        object Fresh : Plan()
    }

    /** [expected] is the size the release lists for the asset (0 = unknown). */
    fun plan(finishedLen: Long, partLen: Long, expected: Long): Plan = when {
        expected > 0 && finishedLen == expected -> Plan.UseCached
        expected > 0 && partLen in 1 until expected -> Plan.Resume(partLen)
        else -> Plan.Fresh
    }

    /** "bytes START-END/TOTAL" must start where we resumed and (when known) describe a file of the expected size. */
    fun contentRangeOk(header: String?, from: Long, expected: Long): Boolean {
        val m = Regex("bytes\\s+(\\d+)-(\\d+)/(\\d+)").matchEntire(header?.trim().orEmpty()) ?: return false
        val (s, _, t) = m.destructured
        return s.toLong() == from && (expected <= 0 || t.toLong() == expected)
    }

    fun isOurs(name: String) = name.startsWith("DFast-") && (name.endsWith(".apk") || name.endsWith(".apk.part"))

    /** Our APK files in the folder that are not the one for this release (older or newer versions, other ABIs, leftovers). */
    fun stale(names: List<String>, keep: String): List<String> =
        names.filter { isOurs(it) && it != keep && it != "$keep.part" }

    private fun nums(v: String): List<Int>? =
        Regex("^(\\d+(?:\\.\\d+)*)").find(v)?.value?.split('.')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.isNotEmpty() }

    /** true when [a] is older than or equal to [b] (numeric parts only, missing parts count as 0). */
    fun notNewer(a: List<Int>, b: List<Int>): Boolean {
        for (i in 0 until maxOf(a.size, b.size)) { val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }; if (x != y) return x < y }
        return true
    }

    /** DFast APKs (and parts) in the folder whose version in the file name is the installed one or older: already installed or superseded. Unknown names are kept. */
    fun installedOrOlder(names: List<String>, installedVersionName: String): List<String> {
        val inst = nums(installedVersionName) ?: return emptyList()
        return names.filter { isOurs(it) && (nums(it.removePrefix("DFast-"))?.let { v -> notNewer(v, inst) } ?: false) }
    }

    /** Expected SHA-256 of [assetName] from a "hash  name" checksum list, or null. */
    fun expectedSha(sums: String, assetName: String): String? =
        sums.lineSequence().map { it.trim().split(Regex("\\s+"), limit = 2) }
            .firstOrNull { it.size == 2 && it[1].trimStart('*') == assetName && it[0].length == 64 }?.get(0)?.lowercase()

    fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i -> val b = ByteArray(65536); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
