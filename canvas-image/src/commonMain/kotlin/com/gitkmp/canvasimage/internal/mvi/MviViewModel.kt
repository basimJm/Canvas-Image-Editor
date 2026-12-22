package com.gitkmp.canvasimage.internal.mvi

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.updateAndGet

/**
 * Base for all SDK feature state holders (Model-View-Intent).
 *
 * - **State [S]**: single immutable source of truth, exposed as [state].
 * - **Intent [I]**: every user action or platform event, sent through [dispatch].
 * - **Effect [E]**: one-off commands for the UI/platform layer (launch a picker, deliver a result),
 *   exposed as [effects] and delivered exactly once.
 *
 * State changes happen only in the pure [reduce] function; side effects are requested only from
 * [handle] via [emit]. [dispatch] is thread-safe and never blocks.
 */
internal abstract class MviViewModel<S : Any, I : Any, E : Any>(initialState: S) : ViewModel() {
    private val _state = MutableStateFlow(initialState)
    private val _effects = Channel<E>(Channel.UNLIMITED)

    val state: StateFlow<S> = _state.asStateFlow()
    val effects: Flow<E> = _effects.receiveAsFlow()

    fun dispatch(intent: I) {
        var previous: S? = null
        val newState = _state.updateAndGet {
            previous = it
            reduce(it, intent)
        }
        handle(intent, checkNotNull(previous), newState)
    }

    /** Pure function: must not perform side effects, since it may be retried under contention. */
    protected abstract fun reduce(state: S, intent: I): S

    /** Called once per intent with the state before and after it; emit effects here. */
    protected open fun handle(intent: I, previous: S, newState: S) {}

    protected fun emit(effect: E) {
        _effects.trySend(effect)
    }

    /** Completes [effects] after buffered effects are consumed. Called on clear; also usable from tests. */
    internal fun closeEffects() {
        _effects.close()
    }

    override fun onCleared() {
        closeEffects()
    }
}
