package com.lookora.app.data

import com.google.gson.Gson
import com.lookora.app.BuildConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    @Provides @Singleton fun gson(): Gson = Gson()

    @Provides @Singleton fun api(gson: Gson): LookoraApi {
        val client = OkHttpClient.Builder().callTimeout(35, TimeUnit.SECONDS).build()
        return Retrofit.Builder().baseUrl(BuildConfig.API_URL).client(client)
            .addConverterFactory(GsonConverterFactory.create(gson)).build().create(LookoraApi::class.java)
    }
}

@Singleton
class Repository @Inject constructor(private val api: LookoraApi, private val preferences: Preferences) {
    private val sessionLock = Mutex()

    suspend fun login(input: Credentials) = sessionLock.withLock {
        val session = api.login(input)
        require(session.profile.role != "ADMIN") { "Administrators sign in through the web dashboard." }
        preferences.saveSession(session)
    }

    suspend fun register(input: Registration) = sessionLock.withLock {
        preferences.saveSession(api.register(input))
    }

    suspend fun logout() = sessionLock.withLock {
        val session = preferences.session.first()
        if (session != null) {
            try {
                api.logout(Refresh(session.refreshToken))
            } catch (error: HttpException) {
                if (error.code() != 401) throw error
            }
        }
        preferences.saveSession(null)
    }

    suspend fun profile(name: String) {
        val updated = auth { api.profile(it, ProfileForm(name)) }
        sessionLock.withLock {
            val session = preferences.session.first()
            if (session?.profile?.id == updated.id) preferences.saveSession(session.copy(profile = updated))
        }
    }

    suspend fun categories() = api.categories()
    suspend fun discover(text: String, city: String, category: String?, coords: Pair<Double, Double>?, offset: Int) =
        api.discover(text, city, category, coords?.first, coords?.second, offset)
    suspend fun details(salon: String) = api.details(salon)
    suspend fun slots(salon: String, service: String, staff: String, date: String) = api.slots(salon, service, staff, date)
    suspend fun favorites() = auth(api::favorites)
    suspend fun favorite(salon: String, saved: Boolean) = auth {
        if (saved) api.favorite(it, salon) else api.unfavorite(it, salon)
    }
    suspend fun visits(offset: Int) = auth { api.visits(it, offset) }
    suspend fun book(input: BookingForm) = auth { api.book(it, input) }
    suspend fun rescheduleSlots(booking: String, date: String) = auth { api.rescheduleSlots(it, booking, date) }
    suspend fun reschedule(booking: String, input: RescheduleForm) = auth { api.reschedule(it, booking, input) }
    suspend fun cancel(booking: String) = auth { api.cancel(it, booking) }
    suspend fun review(booking: String, input: ReviewForm) = auth { api.review(it, booking, input) }
    suspend fun complain(booking: String, input: ComplaintForm) = auth { api.complain(it, booking, input) }
    suspend fun assistant(input: AssistantForm) = auth { api.assistant(it, input) }
    suspend fun owned() = auth(api::owned)
    suspend fun ownedDetails(salon: String) = auth { api.ownedDetails(it, salon) }
    suspend fun saveSalon(salon: String?, input: SalonForm) = auth {
        if (salon == null) api.createSalon(it, input) else api.updateSalon(it, salon, input)
    }
    suspend fun saveService(salon: String, service: String?, input: ServiceForm) = auth {
        if (service == null) api.createService(it, salon, input) else api.updateService(it, salon, service, input)
    }
    suspend fun saveStaff(salon: String, staff: String?, input: StaffForm) = auth {
        if (staff == null) api.createStaff(it, salon, input) else api.updateStaff(it, salon, staff, input)
    }
    suspend fun setHours(salon: String, day: Int, input: HoursForm?) = auth {
        if (input == null) api.closeDay(it, salon, day) else api.setHours(it, salon, day, input)
    }
    suspend fun availability(salon: String, staff: String) = auth { api.availability(it, salon, staff) }
    suspend fun addAvailability(salon: String, staff: String, input: AvailabilityForm) =
        auth { api.addAvailability(it, salon, staff, input) }
    suspend fun deleteAvailability(salon: String, staff: String, window: String) =
        auth { api.deleteAvailability(it, salon, staff, window) }
    suspend fun ownerVisits(salon: String, offset: Int) = auth { api.ownerVisits(it, salon, offset) }
    suspend fun status(booking: String, value: String) = auth { api.setStatus(it, booking, StatusForm(value)) }
    suspend fun overview(salon: String) = auth { api.overview(it, salon) }

    private suspend fun <T> auth(request: suspend (String) -> T): T {
        val original = preferences.session.first() ?: error("Sign in to continue.")
        return try {
            request("Bearer ${original.accessToken}")
        } catch (error: HttpException) {
            if (error.code() != 401) throw error
            val active = sessionLock.withLock {
                val saved = preferences.session.first() ?: throw error
                if (saved.profile.id != original.profile.id) throw error
                if (saved.accessToken != original.accessToken) saved else {
                    try {
                        api.refresh(Refresh(saved.refreshToken)).also { preferences.saveSession(it) }
                    } catch (refreshError: HttpException) {
                        if (refreshError.code() == 401) preferences.saveSession(null)
                        throw refreshError
                    }
                }
            }
            request("Bearer ${active.accessToken}")
        }
    }
}
