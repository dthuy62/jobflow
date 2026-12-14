package me.dthuy.jobflow.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import me.dthuy.jobflow.core.common.ErrorReporter
import me.dthuy.jobflow.core.common.LogcatErrorReporter

@Module
@InstallIn(SingletonComponent::class)
interface ErrorReportingModule {
    @Binds
    fun bindErrorReporter(impl: LogcatErrorReporter): ErrorReporter
}
