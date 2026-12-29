package com.maino.evolve.di

import com.maino.evolve.data.EvolveDatabase
import com.maino.evolve.data.EvolveSettingsRepository
import com.maino.evolve.data.EventRepository
import com.maino.evolve.data.GenomeRepository
import com.maino.evolve.data.WorkflowRepository
import com.maino.evolve.data.WorkflowRunJournal
import com.maino.evolve.data.provideEvolveSettingsDataStore
import com.maino.evolve.presentation.EvolveViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.dsl.module

val appModule = module {
    single { EvolveDatabase.getInstance(androidContext()) }
    single { EventRepository(get<EvolveDatabase>().eventDao()) }
    single { WorkflowRepository(get<EvolveDatabase>().workflowDao()) }
    single { GenomeRepository(get<EvolveDatabase>().genomeDao()) }
    single { WorkflowRunJournal(get<EvolveDatabase>().workflowRunDao()) }
    single { EvolveSettingsRepository(provideEvolveSettingsDataStore(androidContext())) }
    single { createApprovedWorkflowDispatcher(get(), get()) }
    viewModel {
        EvolveViewModel(
            eventRepository = get(),
            workflowRepository = get(),
            genomeRepository = get(),
            runJournal = get(),
            approvedDispatcher = get(),
            settingsRepository = get()
        )
    }
}
