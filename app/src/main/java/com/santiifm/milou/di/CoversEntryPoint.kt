package com.santiifm.milou.di

import com.santiifm.milou.data.library.CoverRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Milou r: lets composables look up box art without a view model of their own. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface CoversEntryPoint {
    fun coverRepository(): CoverRepository
}
