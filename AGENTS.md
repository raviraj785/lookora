# Lookora contributor instructions

- Read `docs/PROGRESS.md` before starting a phase. Record implemented work, commands, results, and outstanding items after verification.
- Keep the Java backend a modular monolith. Place authentication, catalog, booking, administration, and assistant code in feature packages under `com.lookora`.
- Put schema changes in forward-only Flyway migrations. Keep the PostgreSQL exclusion constraint as the final authority for staff booking conflicts.
- Keep credentials out of source, clients, and logs. Check resource ownership on the server and validate all client and model input.
- Use Kotlin, Compose, and Material 3 for native Android screens. Keep network calls behind repositories and screen state in view models. Registration must never require gender identity.
- Use real catalog data for assistant results and require an explicit user action before creating bookings.
- Verify backend changes with `mvn verify`, dashboard changes with `npm ci` and `npm run build`, and Android changes with the Gradle wrapper when available.
