package com.lookora.assistant;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.lookora.booking.BookingService;
import com.lookora.catalog.CatalogModels;
import com.lookora.catalog.CatalogService;

@Service
class AssistantService {
    record Offer(UUID salonId, UUID serviceId, UUID staffId, String salonName, String serviceName, String staffName,
            int priceMinor, String currency, OffsetDateTime startsAt, OffsetDateTime endsAt) {}
    record Reply(String message, List<CatalogModels.Result> salons, List<Offer> offers, boolean fallback) {}
    private record Search(String service, String city, LocalDate date, LocalTime time) {}
    private static final Pattern DATE = Pattern.compile("\\b[0-9]{4}-[0-9]{2}-[0-9]{2}\\b");
    private static final Map<String, String> HINDI_SERVICES = Map.of(
            "बाल कट", "haircut", "हेयरकट", "haircut", "दाढ़ी", "beard", "मैनीक्योर", "manicure",
            "पेडीक्योर", "pedicure", "फेशियल", "facial", "मालिश", "massage");
    private static final Map<String, String> HINDI_CITIES = Map.of(
            "पुणे", "Pune", "मुंबई", "Mumbai", "दिल्ली", "Delhi", "बेंगलुरु", "Bengaluru",
            "चेन्नई", "Chennai", "हैदराबाद", "Hyderabad", "कोलकाता", "Kolkata");
    private static final List<String> TERMS = List.of("haircut", "hair color", "beard trim", "manicure", "pedicure",
            "facial", "massage", "waxing", "hair", "nails", "skin", "grooming", "wellness", "beard", "spa");
    private final Cache<UUID, AtomicInteger> allowance =
            Caffeine.newBuilder().maximumSize(20_000).expireAfterWrite(Duration.ofMinutes(1)).build();
    private final Semaphore modelCapacity = new Semaphore(8);
    private final GeminiPlanner gemini;
    private final CatalogService catalog;
    private final BookingService bookings;

    AssistantService(GeminiPlanner gemini, CatalogService catalog, BookingService bookings) {
        this.gemini = gemini;
        this.catalog = catalog;
        this.bookings = bookings;
    }

    Reply search(UUID user, AssistantController.Input input) {
        if (allowance.get(user, ignored -> new AtomicInteger()).incrementAndGet() > 10) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Try the assistant again in a minute");
        }
        var history = (input.history() == null ? List.<AssistantController.Turn>of() : input.history()).stream()
                .filter(turn -> "user".equals(turn.role())).map(AssistantController.Turn::text).toList();
        var today = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        var parsed = java.util.Optional.<GeminiPlanner.Plan>empty();
        if (modelCapacity.tryAcquire()) {
            try {
                parsed = gemini.plan(input.message(), history, today);
            } finally {
                modelCapacity.release();
            }
        }
        var fallback = fallback(input.message(), history, today);
        var plan = parsed.orElse(null);
        var search = plan == null ? fallback : new Search(
                preferred(plan.service(), fallback.service(), 80), preferred(plan.city(), fallback.city(), 100),
                plan.date() == null || plan.date().isBlank() ? fallback.date() : date(plan.date()),
                time(plan.time()));

        if (search.service().isBlank() && search.city().isBlank()) {
            return reply(input.language(), "Tell me the service and city you’re looking for.", "आप कौन-सी सेवा और किस शहर में ढूँढ रहे हैं?",
                    List.of(), List.of(), plan == null);
        }
        List<CatalogModels.Result> salons = catalog.discover(search.service(), search.city(), null, null, null, 25, 0, 6);
        if (salons.isEmpty()) {
            return reply(input.language(), "I didn’t find a verified match. Try another service or city.",
                    "कोई सत्यापित सैलून नहीं मिला। दूसरी सेवा या शहर आज़माएँ।", salons, List.of(), plan == null);
        }
        List<Offer> offers = new ArrayList<>();
        if (!search.service().isBlank()) {
            for (var result : salons) {
                offers.addAll(offers(result.salon(), search));
            }
        }
        if (search.date() != null) {
            if (offers.stream().noneMatch(offer -> offer.startsAt() != null)) {
                return reply(input.language(), "I found these salons. I couldn’t find an open appointment for that request.",
                        "ये सैलून मिले। दिए गए समय पर कोई उपलब्ध अपॉइंटमेंट नहीं मिला।", salons, offers, plan == null);
            }
            return reply(input.language(), "These times are available now. Review an appointment to confirm it.",
                    "ये समय अभी उपलब्ध हैं। पुष्टि करने से पहले अपॉइंटमेंट की जानकारी देखें।", salons, offers, plan == null);
        }
        return reply(input.language(), "Here are matching salons. Share a date to check appointment times.",
                "ये सैलून आपके अनुरोध से मेल खाते हैं। समय देखने के लिए तारीख बताएँ।", salons, offers, plan == null);
    }

    private List<Offer> offers(CatalogModels.Salon salon, Search search) {
        CatalogModels.Details details;
        try {
            details = catalog.details(salon.id());
        } catch (ResponseStatusException ex) {
            if (ex.getStatusCode().value() != 404) { throw ex; }
            return List.of();
        }
        var categories = catalog.categories().stream().filter(category -> category.name().equalsIgnoreCase(search.service()))
                .map(CatalogModels.Category::id).toList();
        var services = details.services().stream().filter(service -> categories.contains(service.categoryId())
                || (service.name() + " " + service.description()).toLowerCase(Locale.ROOT)
                    .contains(search.service().toLowerCase(Locale.ROOT))).limit(2).toList();
        var result = new ArrayList<Offer>();
        for (var service : services) {
            Offer priced = new Offer(salon.id(), service.id(), null, salon.name(), service.name(), null,
                    service.priceMinor(), salon.currency(), null, null);
            Offer available = null;
            if (search.date() != null) {
                for (var member : details.staff().stream().filter(staff -> staff.serviceIds().contains(service.id())).limit(3).toList()) {
                    available = firstSlot(salon, service, member, search);
                    if (available != null) { break; }
                }
            }
            result.add(available == null ? priced : available);
        }
        return result;
    }

    private Offer firstSlot(CatalogModels.Salon salon, CatalogModels.Service service, CatalogModels.Staff staff, Search search) {
        try {
            var quote = bookings.slots(salon.id(), service.id(), staff.id(), search.date());
            var zone = ZoneId.of(salon.timezone());
            return quote.slots().stream().filter(slot -> search.time() == null
                    || !slot.startsAt().atZoneSameInstant(zone).toLocalTime().isBefore(search.time()))
                    .findFirst().map(slot -> new Offer(salon.id(), service.id(), staff.id(), quote.salonName(),
                            quote.serviceName(), quote.staffName(), quote.priceMinor(), quote.currency(), slot.startsAt(), slot.endsAt()))
                    .orElse(null);
        } catch (ResponseStatusException ex) {
            if (ex.getStatusCode().value() != 400 && ex.getStatusCode().value() != 404) { throw ex; }
            return null;
        }
    }

    private Search fallback(String message, List<String> history, LocalDate today) {
        String context = String.join(" ", history);
        String current = normalized(message);
        String previous = normalized(context);
        String service = preferred(serviceIn(current), serviceIn(previous), 80);
        String city = preferred(catalog.cityIn(current), catalog.cityIn(previous), 100);
        var matcher = DATE.matcher(message);
        LocalDate day = matcher.find() ? date(matcher.group()) : null;
        if (day == null && (word(current, "tomorrow") || word(current, "कल"))) { day = today.plusDays(1); }
        if (day == null && (word(current, "today") || word(current, "आज"))) { day = today; }
        return new Search(service, city, day, null);
    }

    private static String normalized(String value) {
        String text = value.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{M}0-9]+", " ").strip();
        for (var city : HINDI_CITIES.entrySet()) {
            text = text.replace(city.getKey(), city.getValue().toLowerCase(Locale.ROOT));
        }
        return text;
    }

    private static String serviceIn(String text) {
        for (var service : HINDI_SERVICES.entrySet()) {
            if (text.contains(service.getKey())) { return service.getValue(); }
        }
        return TERMS.stream().filter(term -> word(text, term)).findFirst().orElse("");
    }

    private static boolean word(String source, String term) {
        return (" " + source + " ").contains(" " + term + " ");
    }

    private static String preferred(String value, String fallback, int max) {
        return value == null || value.isBlank() || value.strip().length() > max ? fallback : value.strip();
    }

    private static LocalDate date(String value) {
        try {
            return value == null ? null : LocalDate.parse(value);
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    private static LocalTime time(String value) {
        try {
            return value == null ? null : LocalTime.parse(value);
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    private static Reply reply(String language, String english, String hindi, List<CatalogModels.Result> salons,
            List<Offer> offers, boolean fallback) {
        return new Reply("hi".equals(language) ? hindi : english, salons, offers, fallback);
    }
}
