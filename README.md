# Lookora

**Your Style. Your Identity.**

Lookora is an inclusive salon, beauty, grooming, and wellness marketplace.

| Directory | Purpose |
| --- | --- |
| `backend/` | Java 21, Spring Boot 4.2, PostgreSQL and Flyway |
| [`android-app/`](android-app/README.md) | Compose application for customers and salon owners |
| [`admin-dashboard/`](admin-dashboard/README.md) | React and TypeScript administration dashboard |
| `docs/` | Implementation progress and verification |

## Run the backend locally

1. Copy `.env.example` to `.env`. Set a PostgreSQL password and give `JWT_SECRET` a Base64-encoded random value of at least 32 bytes. Generate one with `openssl rand -base64 32`. Set both `LOOKORA_ADMIN_EMAIL` and `LOOKORA_ADMIN_PASSWORD` if you want to provision the initial administrator.
2. Run `docker compose up --build`.
3. Visit [Swagger UI](http://localhost:8080/swagger-ui/index.html) or check [backend health](http://localhost:8080/actuator/health).

To run without a backend container, start PostgreSQL, export the settings from `.env` in your shell, and run `mvn spring-boot:run` from `backend/`. Spring Boot reads environment variables directly. Flyway applies migrations on startup.

To run the clients, follow the [Android setup](android-app/README.md) and [dashboard setup](admin-dashboard/README.md). Administrators verify owner-created salons through the dashboard. The APK connects to the local backend from a configured emulator or USB device.

## Authentication

| Endpoint | Purpose |
| --- | --- |
| `POST /api/auth/register` | Register with `email`, `displayName`, `password`, and optional `role`. The default is `CUSTOMER`. |
| `POST /api/auth/login` | Sign in with `email` and `password`. |
| `GET /api/auth/me` | Read the signed-in profile using the access token. |
| `PATCH /api/auth/me` | Update the signed-in user's display name. |
| `POST /api/auth/refresh` | Exchange a `refreshToken` for a new token pair. Store the returned pair together. |
| `POST /api/auth/logout` | Revoke a `refreshToken`. An issued access token expires after 15 minutes. |

Public registration supports `CUSTOMER` and `SALON_OWNER`. Access tokens go in the `Authorization: Bearer <token>` header. Refresh tokens expire after 30 days and rotate on each exchange. The development server limits login, registration, and refresh requests to 20 per minute per remote IP and endpoint.

## Salon and booking setup

- Salon owners register a salon, add services and staff, assign services to staff, and set same-day working hours in the salon's time zone. Registered salons are pending until an administrator verifies them.
- Customers can search verified salons by service, category, city, or distance. They choose a staff member and a time from the salon's schedule.
- Booking requests carry the price and currency the customer reviewed. The backend checks both before writing the appointment and storing the service price snapshot.
- The database prevents overlapping appointments for the same staff member. Cancellation releases that appointment's time.
- The owner insights view totals completed booking value by currency. These totals describe booking value, independent of payment settlement.

## Assistant

The Android assistant supports English and Hindi. Spring AI uses Gemini to extract search parameters. Lookora reads verified salons, prices, and available slots from PostgreSQL. When Gemini is configured, it receives the current message and recent user turns for search interpretation. The service stores no assistant chat history on the backend.

Set `GEMINI_API_KEY` on the backend to enable Gemini. Without it, or if Gemini is unavailable, the assistant uses catalog and keyword search. A booking begins when the customer reviews the actual offer and taps **Confirm booking**. The server checks the price and availability again at confirmation.

## Verification

From `backend/`, run `mvn verify`. The integration suite starts an isolated PostgreSQL instance on a local port using embedded PostgreSQL binaries. Run the tests as a non-root user.

To use a separately managed PostgreSQL instance, set `LOOKORA_TEST_EXTERNAL_DB=true` and point `DATABASE_URL`, `POSTGRES_USER`, and `POSTGRES_PASSWORD` to an empty, disposable test database before running Maven. The tests apply the schema and insert fixtures.

See [implementation progress](docs/PROGRESS.md) for the current state.

## Deployment

See [Railway, Vercel, and Android deployment instructions](docs/DEPLOYMENT.md).
