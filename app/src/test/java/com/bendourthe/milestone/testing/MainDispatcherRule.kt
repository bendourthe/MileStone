package com.bendourthe.milestone.testing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/**
 * The only place unit tests set `Dispatchers.Main`. It wraps @Before and @After, so Main is set before a test's setup and
 * reset after its teardown.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(val dispatcher: CoroutineDispatcher = UnconfinedTestDispatcher()) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}

/**
 * Ends the model's coroutines and waits for them. A model left running over a Room database still dispatches to Main from
 * Room's threads, and collides with the next test's `setMain`.
 */
fun ViewModel.closeAndJoin(): Unit = runBlocking { viewModelScope.coroutineContext[Job]!!.cancelAndJoin() }
