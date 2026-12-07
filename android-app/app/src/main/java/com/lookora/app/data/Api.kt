package com.lookora.app.data

import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

data class Profile(val id: String, val email: String, val displayName: String, val role: String)
data class Session(val accessToken: String, val refreshToken: String, val profile: Profile)
data class Credentials(val email: String, val password: String)
data class Registration(val email: String, val password: String, val displayName: String, val role: String)
data class Refresh(val refreshToken: String)
data class ProfileForm(val displayName: String)
data class Category(val id: String, val name: String)
data class Salon(
    val id: String, val name: String, val description: String, val address: String, val city: String,
    val latitude: Double?, val longitude: Double?, val timezone: String, val currency: String,
    val verificationStatus: String,
)
data class SalonResult(val salon: Salon, val distanceKm: Double?)
data class SalonForm(
    val name: String, val description: String, val address: String, val city: String,
    val latitude: Double?, val longitude: Double?, val timezone: String, val currency: String,
)
data class Service(
    val id: String, val categoryId: String, val name: String, val description: String,
    val priceMinor: Int, val durationMinutes: Int, val active: Boolean,
)
data class ServiceForm(
    val categoryId: String, val name: String, val description: String, val priceMinor: Int,
    val durationMinutes: Int, val active: Boolean,
)
data class Staff(val id: String, val displayName: String, val active: Boolean, val serviceIds: Set<String>)
data class StaffForm(val displayName: String, val active: Boolean, val serviceIds: Set<String>)
data class Hours(val weekday: Int, val opensAt: String, val closesAt: String)
data class HoursForm(val opensAt: String, val closesAt: String)
data class Availability(val id: String, val startsAt: String, val endsAt: String, val available: Boolean)
data class AvailabilityForm(val startsAt: String, val endsAt: String, val available: Boolean)
data class Review(val id: String, val rating: Int, val body: String)
data class ReviewForm(val rating: Int, val body: String)
data class ComplaintForm(val body: String)
data class Details(val salon: Salon, val services: List<Service>, val staff: List<Staff>, val hours: List<Hours>, val reviews: List<Review>)
data class Slot(val startsAt: String, val endsAt: String)
data class Quote(val salonName: String, val serviceName: String, val staffName: String,
    val priceMinor: Int, val currency: String, val slots: List<Slot>)
data class Appointment(
    val id: String, val salonId: String, val salonName: String, val staffId: String, val staffName: String,
    val serviceId: String, val serviceName: String, val startsAt: String, val endsAt: String,
    val status: String, val priceMinor: Long, val currency: String,
)
data class BookingForm(val salonId: String, val serviceId: String, val staffId: String, val startsAt: String,
    val priceMinor: Int, val currency: String, val confirmed: Boolean)
data class RescheduleForm(val startsAt: String, val confirmed: Boolean)
data class StatusForm(val status: String)
data class Revenue(val currency: String, val completedBookings: Long, val bookedValueMinor: Long)
data class Overview(val upcoming: Long, val completed: Long, val cancelled: Long, val revenue: List<Revenue>)
data class AssistantTurn(val role: String, val text: String)
data class AssistantForm(val message: String, val language: String, val history: List<AssistantTurn>)
data class AssistantOffer(
    val salonId: String, val serviceId: String, val staffId: String?, val salonName: String, val serviceName: String,
    val staffName: String?, val priceMinor: Int, val currency: String, val startsAt: String?, val endsAt: String?,
)
data class AssistantReply(val message: String, val salons: List<SalonResult>, val offers: List<AssistantOffer>, val fallback: Boolean)

interface LookoraApi {
    @POST("api/auth/login") suspend fun login(@Body input: Credentials): Session
    @POST("api/auth/register") suspend fun register(@Body input: Registration): Session
    @POST("api/auth/refresh") suspend fun refresh(@Body input: Refresh): Session
    @POST("api/auth/logout") suspend fun logout(@Body input: Refresh)
    @PATCH("api/auth/me") suspend fun profile(@Header("Authorization") auth: String, @Body input: ProfileForm): Profile

    @GET("api/catalog/categories") suspend fun categories(): List<Category>
    @GET("api/catalog/salons") suspend fun discover(
        @Query("q") text: String, @Query("city") city: String, @Query("category") category: String?,
        @Query("latitude") latitude: Double?, @Query("longitude") longitude: Double?, @Query("offset") offset: Int,
    ): List<SalonResult>
    @GET("api/catalog/salons/{salon}") suspend fun details(@Path("salon") salon: String): Details
    @GET("api/catalog/salons/{salon}/slots") suspend fun slots(
        @Path("salon") salon: String, @Query("serviceId") service: String,
        @Query("staffId") staff: String, @Query("date") date: String,
    ): Quote
    @GET("api/customer/favorites") suspend fun favorites(@Header("Authorization") auth: String): List<Salon>
    @PUT("api/customer/favorites/{salon}") suspend fun favorite(@Header("Authorization") auth: String, @Path("salon") salon: String)
    @DELETE("api/customer/favorites/{salon}") suspend fun unfavorite(@Header("Authorization") auth: String, @Path("salon") salon: String)
    @GET("api/customer/bookings") suspend fun visits(@Header("Authorization") auth: String, @Query("offset") offset: Int): List<Appointment>
    @POST("api/customer/bookings") suspend fun book(@Header("Authorization") auth: String, @Body body: BookingForm): Appointment
    @GET("api/customer/bookings/{booking}/slots") suspend fun rescheduleSlots(
        @Header("Authorization") auth: String, @Path("booking") booking: String, @Query("date") date: String,
    ): Quote
    @POST("api/customer/bookings/{booking}/reschedule") suspend fun reschedule(
        @Header("Authorization") auth: String, @Path("booking") booking: String, @Body body: RescheduleForm,
    ): Appointment
    @POST("api/customer/bookings/{booking}/cancel") suspend fun cancel(@Header("Authorization") auth: String, @Path("booking") booking: String): Appointment
    @POST("api/customer/bookings/{booking}/review") suspend fun review(
        @Header("Authorization") auth: String, @Path("booking") booking: String, @Body input: ReviewForm,
    ): Map<String, String>
    @POST("api/customer/bookings/{booking}/complaints") suspend fun complain(
        @Header("Authorization") auth: String, @Path("booking") booking: String, @Body input: ComplaintForm,
    ): Map<String, String>
    @POST("api/customer/assistant")
    suspend fun assistant(@Header("Authorization") auth: String, @Body input: AssistantForm): AssistantReply

    @GET("api/owner/salons") suspend fun owned(@Header("Authorization") auth: String): List<Salon>
    @GET("api/owner/salons/{salon}") suspend fun ownedDetails(@Header("Authorization") auth: String, @Path("salon") salon: String): Details
    @POST("api/owner/salons") suspend fun createSalon(@Header("Authorization") auth: String, @Body input: SalonForm): Salon
    @PUT("api/owner/salons/{salon}") suspend fun updateSalon(@Header("Authorization") auth: String, @Path("salon") salon: String, @Body input: SalonForm): Salon
    @POST("api/owner/salons/{salon}/services") suspend fun createService(
        @Header("Authorization") auth: String, @Path("salon") salon: String, @Body input: ServiceForm,
    ): Service
    @PUT("api/owner/salons/{salon}/services/{service}") suspend fun updateService(
        @Header("Authorization") auth: String, @Path("salon") salon: String, @Path("service") service: String, @Body input: ServiceForm,
    ): Service
    @POST("api/owner/salons/{salon}/staff") suspend fun createStaff(
        @Header("Authorization") auth: String, @Path("salon") salon: String, @Body input: StaffForm,
    ): Staff
    @PUT("api/owner/salons/{salon}/staff/{staff}") suspend fun updateStaff(
        @Header("Authorization") auth: String, @Path("salon") salon: String, @Path("staff") staff: String, @Body input: StaffForm,
    ): Staff
    @PUT("api/owner/salons/{salon}/hours/{day}") suspend fun setHours(
        @Header("Authorization") auth: String, @Path("salon") salon: String, @Path("day") day: Int, @Body input: HoursForm,
    ): Hours
    @DELETE("api/owner/salons/{salon}/hours/{day}") suspend fun closeDay(
        @Header("Authorization") auth: String, @Path("salon") salon: String, @Path("day") day: Int,
    )
    @GET("api/owner/salons/{salon}/staff/{staff}/availability") suspend fun availability(
        @Header("Authorization") auth: String, @Path("salon") salon: String, @Path("staff") staff: String,
    ): List<Availability>
    @POST("api/owner/salons/{salon}/staff/{staff}/availability") suspend fun addAvailability(
        @Header("Authorization") auth: String, @Path("salon") salon: String, @Path("staff") staff: String, @Body input: AvailabilityForm,
    ): Availability
    @DELETE("api/owner/salons/{salon}/staff/{staff}/availability/{window}") suspend fun deleteAvailability(
        @Header("Authorization") auth: String, @Path("salon") salon: String, @Path("staff") staff: String, @Path("window") window: String,
    )
    @GET("api/owner/salons/{salon}/bookings") suspend fun ownerVisits(
        @Header("Authorization") auth: String, @Path("salon") salon: String, @Query("offset") offset: Int,
    ): List<Appointment>
    @PATCH("api/owner/bookings/{booking}/status") suspend fun setStatus(
        @Header("Authorization") auth: String, @Path("booking") booking: String, @Body input: StatusForm,
    ): Appointment
    @GET("api/owner/salons/{salon}/overview") suspend fun overview(
        @Header("Authorization") auth: String, @Path("salon") salon: String,
    ): Overview
}
