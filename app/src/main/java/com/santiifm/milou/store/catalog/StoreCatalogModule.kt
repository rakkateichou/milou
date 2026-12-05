package com.santiifm.milou.store.catalog

import com.santiifm.milou.data.local.MilouDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Milou r: the store catalog's DAO, provided here rather than in upstream's DatabaseModule. */
@Module
@InstallIn(SingletonComponent::class)
object StoreCatalogModule {
    @Provides
    fun provideStoreGamesDao(db: MilouDatabase): StoreGamesDao = db.storeGamesDao()
}
