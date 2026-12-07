# Admin dashboard

Install Node.js 22.12 or later, then run `npm ci` and `npm run dev`. Local development uses `http://localhost:8080` by default. Set `VITE_API_URL` for a different backend or a production build. The backend must allow the dashboard's exact origin through `ADMIN_ORIGIN`.

Run `npm run build` to typecheck and bundle the dashboard to `dist/`.

Only administrator accounts can sign in. The browser keeps access and refresh tokens in memory. Reloading the page requires signing in again.
