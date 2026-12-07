# Deploy Lookora

## Railway backend

1. Create a Railway project with a fresh PostgreSQL service. Keep the database on Railway's private network. Create the backend service from the private GitHub repository and set its root directory to `/backend`. Railway detects the Dockerfile, which runs on Java 21.
2. Set the backend variables below. The PostgreSQL service name in the examples is `Postgres`. Use your deployment's service name in the references.

| Variable | Value |
| --- | --- |
| `SPRING_PROFILES_ACTIVE` | `production` |
| `DATABASE_URL` | `jdbc:postgresql://${{Postgres.PGHOST}}:${{Postgres.PGPORT}}/${{Postgres.PGDATABASE}}?sslmode=require` |
| `POSTGRES_USER` | `${{Postgres.PGUSER}}` |
| `POSTGRES_PASSWORD` | `${{Postgres.PGPASSWORD}}` |
| `JWT_SECRET` | A Base64-encoded random value of at least 32 bytes |
| `ADMIN_ORIGIN` | The exact HTTPS origin of the Vercel dashboard without a trailing slash. Leave blank until the dashboard has a URL. |
| `LOOKORA_ADMIN_EMAIL` | Initial administrator email for the first deployment |
| `LOOKORA_ADMIN_PASSWORD` | Initial administrator password for the first deployment |
| `GEMINI_API_KEY` | Optional Gemini Developer API credential |
| `GEMINI_MODEL` | Optional Gemini model ID. The default is `gemini-3.5-flash-lite`. |
| `OPENAPI_ENABLED` | Defaults to `false` in production. Enable temporarily if public OpenAPI access is needed. |

3. Give the Flyway role permission to install `btree_gist` in the application database. If your PostgreSQL operator preinstalls the extension, confirm it is available before the first deployment. Start with an empty production database. Flyway inserts only the role and category reference rows.
4. In the backend service's deploy settings, set the healthcheck path to `/actuator/health/readiness` and the timeout to 120 seconds. The readiness group requires a healthy database and completed application startup. Generate a Railway HTTPS domain. Railway supplies `PORT` to the container. Confirm readiness and a successful Flyway migration in the logs.
5. After the initial admin can sign in, remove the two bootstrap variables. The stored BCrypt credential remains available. Keep Gemini and JWT credentials among backend secrets.

[Railway Spring Boot guide](https://railway.com/guides/spring-boot) · [Railway monorepo configuration](https://docs.railway.com/deployments/monorepo)

## Vercel admin dashboard

Create a Vercel project from the same repository with `admin-dashboard` as the root directory. Set `VITE_API_URL` to the Railway HTTPS origin and choose Node.js 24. Deploy and set the Railway backend's `ADMIN_ORIGIN` to the resulting dashboard origin. Vercel bundles the API URL into the public frontend build.

[Vite deployments on Vercel](https://vercel.com/docs/frameworks/frontend/vite)

## Android builds

Build Android releases with `-PlookoraApiUrl=https://your-railway-origin/` from `android-app`. Configure a release signing key in Android Studio or your private build environment. For local APK setup and USB forwarding, see the [Android setup guide](../android-app/README.md).

## Verify a deployment

1. Sign in as the administrator and open the overview.
2. Register a salon owner and create a salon with one service, one assigned staff member, and working hours.
3. Verify the salon from the admin dashboard.
4. Register a customer, find the salon, select a slot, and confirm the reviewed price.
5. Confirm the appointment appears under the customer's visits and the owner's bookings. Try the same staff slot from a second customer and check that the backend rejects it.
6. Try an English and a Hindi assistant search. Check the returned price and time against the salon's listing and slots.
