package com.maino.evolve.data

object WorkflowImportIdPolicy {
    fun resolve(baseId: String, suffix: String): String = "$baseId-import-$suffix"
}
