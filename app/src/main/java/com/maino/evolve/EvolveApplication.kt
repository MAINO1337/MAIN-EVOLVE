package com.maino.evolve

import android.app.Application
import android.util.Log
import com.nexflow.core.flowschema.FlowCatalog

/** Installs the pinned, offline NexFlow schema catalog before WorkManager or imports use it. */
class EvolveApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        runCatching {
            assets.open("nexflow/flow-catalog.json").bufferedReader(Charsets.UTF_8).use {
                FlowCatalog.installBundled(it.readText())
            }
        }.onFailure { error ->
            // The app remains fail-closed: an empty catalog cannot certify unknown imported steps.
            Log.e("MainoEvolve", "Bundled automation catalog could not be loaded", error)
        }
    }
}
