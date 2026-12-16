package com.makeyourphoneyours.feature.blocker.di

import android.content.Context
import androidx.room.Room
import com.makeyourphoneyours.core.featureapi.AppFeature
import com.makeyourphoneyours.feature.blocker.BlockerFeature
import com.makeyourphoneyours.feature.blocker.data.db.BlockerDao
import com.makeyourphoneyours.feature.blocker.data.db.BlockerDatabase
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class BlockerBindingModule {

    @Binds
    @IntoSet
    @Singleton
    abstract fun bindBlockerFeature(impl: BlockerFeature): AppFeature
}

@Module
@InstallIn(SingletonComponent::class)
object BlockerDatabaseModule {

    @Provides
    @Singleton
    fun provideBlockerDatabase(
        @ApplicationContext context: Context,
    ): BlockerDatabase = Room.databaseBuilder(
        context,
        BlockerDatabase::class.java,
        "blocker.db",
    ).build()

    @Provides
    fun provideBlockerDao(database: BlockerDatabase): BlockerDao = database.blockerDao()
}
