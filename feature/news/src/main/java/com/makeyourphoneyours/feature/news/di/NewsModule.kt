package com.makeyourphoneyours.feature.news.di

import com.makeyourphoneyours.core.featureapi.AppFeature
import com.makeyourphoneyours.feature.news.NewsFeature
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class NewsBindingModule {

    @Binds
    @IntoSet
    @Singleton
    abstract fun bindNewsFeature(impl: NewsFeature): AppFeature
}
