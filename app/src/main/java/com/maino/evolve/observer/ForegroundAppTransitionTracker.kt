package com.maino.evolve.observer

data class ForegroundAppTransition(val type: String, val packageName: String)

/** Pure reducer for package-level foreground transitions; never records EVOLVE itself. */
class ForegroundAppTransitionTracker(private val ownPackageName: String) {
    private var foregroundPackage: String? = null

    fun onForeground(packageName: String): List<ForegroundAppTransition> {
        if (packageName.isBlank()) return emptyList()
        if (packageName == ownPackageName) {
            val previous = foregroundPackage ?: return emptyList()
            foregroundPackage = null
            return listOf(ForegroundAppTransition("APP_BACKGROUND", previous))
        }
        if (foregroundPackage == packageName) return emptyList()
        val result = mutableListOf<ForegroundAppTransition>()
        foregroundPackage?.let { result += ForegroundAppTransition("APP_BACKGROUND", it) }
        result += ForegroundAppTransition("APP_FOREGROUND", packageName)
        foregroundPackage = packageName
        return result
    }

    fun onBackground(packageName: String): List<ForegroundAppTransition> {
        if (packageName.isBlank() || foregroundPackage != packageName) return emptyList()
        foregroundPackage = null
        return listOf(ForegroundAppTransition("APP_BACKGROUND", packageName))
    }

    fun currentForegroundPackage(): String? = foregroundPackage

    fun reset() { foregroundPackage = null }
}
