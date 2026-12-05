package com.santiifm.milou.di

import com.santiifm.milou.ui.companion.CompanionPrefs
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Milou r: lets the Settings row reach the companion's setting without a view model of its own. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface CompanionEntryPoint {
    fun companionPrefs(): CompanionPrefs
}
