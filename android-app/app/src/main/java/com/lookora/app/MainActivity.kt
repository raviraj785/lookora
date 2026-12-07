package com.lookora.app

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.lookora.app.data.Preferences
import com.lookora.app.data.Repository
import com.lookora.app.ui.Lookora
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import retrofit2.HttpException

@HiltAndroidApp
class LookoraApp : Application()

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val model: LookoraModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { model.startup.value == null }
        enableEdgeToEdge()
        setContent { Lookora(model) }
    }
}

sealed interface Remote<out T> {
    data object Loading : Remote<Nothing>
    data class Ready<T>(val data: T) : Remote<T>
    data class Failed(val message: String) : Remote<Nothing>
}

@HiltViewModel
class LookoraModel @Inject constructor(
    private val repository: Repository,
    private val preferences: Preferences,
    private val gson: Gson,
) : ViewModel() {
    val startup = preferences.settings.combine(preferences.session) { settings, session -> settings to session }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val working = MutableStateFlow(false)
    val busy = working.asStateFlow()
    private val feedback = MutableStateFlow<String?>(null)
    val message = feedback.asStateFlow()
    private val reload = MutableStateFlow(0)
    val generation = reload.asStateFlow()

    fun intro() { viewModelScope.launch { preferences.completeIntro() } }
    fun theme(value: String) { viewModelScope.launch { preferences.theme(value) } }
    fun clearMessage() { feedback.value = null }
    fun notice(text: String) { feedback.value = text }

    fun <T> action(
        successMessage: String? = null,
        after: (T) -> Unit = {},
        block: suspend Repository.() -> T,
    ) {
        if (working.value) return
        working.value = true
        viewModelScope.launch {
            try {
                when (val result = read(block)) {
                    is Remote.Ready -> {
                        after(result.data)
                        feedback.value = successMessage
                    }
                    is Remote.Failed -> feedback.value = result.message
                    Remote.Loading -> Unit
                }
            } finally {
                working.value = false
            }
        }
    }

    fun invalidate() { reload.value += 1 }

    suspend fun <T> read(block: suspend Repository.() -> T): Remote<T> = try {
        Remote.Ready(repository.block())
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Remote.Failed(messageFor(error))
    }

    private data class Problem(val detail: String?, val fields: Map<String, String>?)

    private fun messageFor(error: Exception): String = when (error) {
        is HttpException -> {
            val problem = runCatching {
                val raw = error.response()?.errorBody()?.use { it.string() }
                gson.fromJson(raw, Problem::class.java)
            }.getOrNull()
            problem?.fields?.values?.firstOrNull() ?: problem?.detail ?: when (error.code()) {
                401 -> "Your session has ended. Sign in again."
                404 -> "This item could not be found."
                429 -> "Too many requests. Try again shortly."
                else -> "The request could not be completed. Try again."
            }
        }
        is IOException -> "Check your connection, then try again."
        is IllegalArgumentException, is IllegalStateException -> error.message ?: "Check your entries."
        else -> "Something went wrong. Try again."
    }
}
