package com.memoryvault.app.di

import android.os.LocaleList
import com.memoryvault.app.core.common.date.DateResolver
import com.memoryvault.app.core.common.date.IcuRelativeDates
import com.memoryvault.app.core.common.date.RelativeDateLabeler
import com.memoryvault.app.core.common.date.RelativeDateVocabulary
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.Locale
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DateModule {

    /**
     * Every language the user has set on the phone, in preference order, plus English because
     * people often type English whatever their phone language is.
     */
    private fun userLocales(): List<Locale> {
        val list = LocaleList.getDefault()
        val locales = (0 until list.size()).map { list.get(it) }
        return (locales + Locale.ENGLISH).distinct()
    }

    @Provides
    @Singleton
    fun provideIcuRelativeDates(): IcuRelativeDates = IcuRelativeDates(userLocales())

    @Provides
    fun provideVocabulary(dates: IcuRelativeDates): RelativeDateVocabulary = dates

    @Provides
    fun provideLabeler(dates: IcuRelativeDates): RelativeDateLabeler = dates

    @Provides
    @Singleton
    fun provideDateResolver(vocabulary: RelativeDateVocabulary): DateResolver =
        DateResolver(vocabulary, userLocales())
}
