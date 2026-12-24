package com.hermes.agent.di

import com.hermes.agent.data.todo.TodoDueAlerts
import com.hermes.agent.domain.repository.TodoAlerts
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class TodoAlertsModule {
    @Binds abstract fun bindTodoAlerts(impl: TodoDueAlerts): TodoAlerts
}
