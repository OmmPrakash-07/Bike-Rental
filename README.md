# BikeRental

[![Rental checks](https://github.com/OmmPrakash-07/Bike-Rental/actions/workflows/checks.yml/badge.svg)](https://github.com/OmmPrakash-07/Bike-Rental/actions/workflows/checks.yml)
[![Public site health](https://github.com/OmmPrakash-07/Bike-Rental/actions/workflows/uptime.yml/badge.svg)](https://github.com/OmmPrakash-07/Bike-Rental/actions/workflows/uptime.yml)

Rent a motorcycle or scooter by the hour or day. Riders can compare up to three vehicles, reserve a pickup slot and track their booking. Shop staff can manage the same rental from approval through return, including payments, maintenance and expenses.

**[Live demo](https://bike-rental-phi.vercel.app/) · [Browse the fleet](https://bike-rental-phi.vercel.app/vehicles.html) · [Sign in](https://bike-rental-phi.vercel.app/account.html?mode=login) · [Run locally](#run-locally) · [API reference](#api-reference)**

![BikeRental home page](docs/screenshots/homepage.jpg)

> **Portfolio demo** — The shop details are examples. Payment is collected at pickup. The app records payments and does not charge a card.

## Explore the demo

Try this without an account. Filter the [catalog](https://bike-rental-phi.vercel.app/vehicles.html) by fuel type, save two vehicles and open **Compare** to see their hourly and daily rates side by side. Favourites stay in the current browser.

![Fleet showing vehicle photos and rental rates](docs/screenshots/fleet.jpg)

| Stage | Rider | Shop administrator |
| --- | --- | --- |
| Choose | Filter by budget, fuel and availability. Check specifications and reviews. | Add photos, edit rates and pause vehicles for maintenance. |
| Reserve | Verify email, choose a pickup time and duration, then apply a coupon. | Review requests and approve or reject each booking. |
| Before pickup | Track status in **My Bookings**, reschedule eligible requests or cancel a pending booking. | Check the pickup schedule and amounts due. |
| Pickup and return | Pay at pickup and download a PDF summary or payment receipt. | Record payments, deposits, returns and late fees manually. |
| After the ride | Rate an eligible booking once and leave an optional public review. | Review monthly revenue, expenses, profit and popular vehicles. |

The admin dashboard also tracks maintenance history, fuel purchases and staff activity. Export reports for a selected period or download an Excel workbook of collected payments and discounts.

### Booking rules

- **Availability** — A pending request holds its time slot. The API checks for conflicting reservations. Cancellation releases the slot. A vehicle with an active or upcoming pending or approved reservation cannot enter maintenance.
- **Overnight pricing** — Rental hours are 8 AM–10 PM in India. An hourly rental crossing closing time has a 12-hour minimum. For example, a three-hour ride starting at 8 PM is billed for at least 12 hours.
- **Coupons** — Apply one percentage code per request. The server checks validity in `Asia/Kolkata` and recalculates the total. Admins can disable a code for future bookings.
- **Accounting** — Profit is recorded rent and late fees received minus recorded expenses. Refundable deposits are excluded. Payment receipts require a recorded payment.
- **Customer restrictions** — Blacklisting blocks new requests and rescheduling. Customers retain access to their account and existing bookings.

### Sign-in and notifications

Customers and admins share a [sign-in page](https://bike-rental-phi.vercel.app/account.html?mode=login). Customers verify their email at signup and can reset a forgotten password by email. A successful reset invalidates earlier customer sessions.

**Enable admin two-factor authentication**

1. Sign in as an admin and open **Account security & sessions**.
2. Enter the current password and select **Set up authenticator**.
3. Scan the QR code in an authenticator app or enter the time-based setup key manually. The browser generates the QR locally. Complete setup within 10 minutes.
4. Store the single-use recovery code privately, enter the current six-digit code and select **Verify and enable**.
5. Sign in again with the next code. Using the recovery code with the password disables 2FA and signs out existing sessions.

Keep setup keys, QR screenshots and recovery codes out of issues and commits.

**Booking updates** — Riders can opt in to push alerts per device on supported browsers. On iPhone or iPad, open the installed Home Screen app. Email confirmations go to eligible verified customers after approval. A reminder can follow in the two hours before pickup. A sleeping API can delay or miss scheduled mail.

## Architecture

```mermaid
flowchart LR
    UI["Vercel · HTML, CSS, JavaScript"] -->|HTTPS| API["Render · Spring Boot in Docker"]
    API -->|MySQL over TLS| DB["TiDB Cloud"]
    API --> Photos["Cloudinary · photos"]
    API --> Mail["Brevo · email"]
    API --> Push["Web Push · booking alerts"]
```

| Directory | Contents |
| --- | --- |
| [frontend](frontend/) | Public catalog, account screens, admin dashboard, installable web app and service worker |
| [backend](backend/) | Java 17, Spring Boot, JWT authentication, persistence, scheduled tasks and integration tests |
| [Workflows](.github/workflows/) | Build checks, browser tests and public uptime checks |

## Run locally

Install Git, JDK 17, MySQL and Python 3. The repository includes the Maven Wrapper.

### 1. Clone the project

```sh
git clone https://github.com/OmmPrakash-07/Bike-Rental.git
cd Bike-Rental
```

In your local MySQL client, create the application database and use an account with permission to create and update its tables.

```sql
CREATE DATABASE IF NOT EXISTS bike_rental;
```

### 2. Start the API

Set the variables below in the backend terminal or your IDE. Use local development credentials. Spring Boot reads the process environment. The default profile uses local MySQL, while the Dockerfile activates the Render profile.

| Variable | Value or purpose |
| --- | --- |
| `MYSQLHOST`, `MYSQLPORT`, `MYSQLDATABASE` | Local defaults are `localhost`, `3306` and `bike_rental`. Use the TiDB hostname and port `4000` on Render. |
| `MYSQLUSER`, `MYSQLPASSWORD` | Database credentials for the selected environment |
| `JWT_SECRET`, `JWT_EXPIRY_HOURS` | Use at least 32 random bytes for the signing secret. Tokens default to 24 hours. |
| `ADMIN_USERNAME`, `ADMIN_PASSWORD` | Credentials for the admin login |
| `CORS_ALLOWED_ORIGINS` | Use `http://localhost:5500` locally and the exact frontend origin in production. |
| `BREVO_API_KEY`, `BREVO_SENDER_EMAIL`, `BREVO_SENDER_NAME` | API key, verified sender and display name for signup emails |
| `EMAIL_OTP_EXPIRY_MINUTES`, `EMAIL_OTP_RESEND_SECONDS`, `EMAIL_OTP_MAX_ATTEMPTS` | Defaults are `5`, `60` and `5` |
| `CLOUDINARY_URL` | For new hosted uploads, set the value in the form `cloudinary://API_KEY:API_SECRET@CLOUD_NAME`. Keep it server-side. |
| `GEMINI_API_KEY`, `GEMINI_MODEL` | Optional admin specification lookup |
| `PORT` | Defaults to `8080` locally. Render supplies the production port. |

**Windows PowerShell**

```powershell
cd backend
.\mvnw.cmd spring-boot:run
```

**macOS or Linux**

```sh
cd backend
sh mvnw spring-boot:run
```

Check [local health](http://localhost:8080/api/health) and [local inventory](http://localhost:8080/api/bikes). An empty database returns `[]` from the inventory endpoint.

### 3. Start the frontend

[frontend/config.js](frontend/config.js) points to production by default. For local testing, change the value in your working copy before opening the site.

```js
window.BIKE_RENTAL_CONFIG = {
  API_BASE_URL: "http://localhost:8080"
};
```

From the repository root in a second terminal, run the following command. On Windows, use `py` if `python` is unavailable.

```sh
python -m http.server 5500 --directory frontend
```

Open [the local catalog](http://localhost:5500/vehicles.html). Keep the local API URL out of production commits.

**First run** — Sign in with your local admin credentials and add a vehicle with hourly and daily rates. A fresh database has no production vehicles or customer records. Configure Brevo before testing real customer email delivery.

## Tests and monitoring

From `backend/`, run the integration suite against an isolated test environment.

```sh
sh mvnw -Dtest=RentalFlowTest test
```

On Windows use `.\mvnw.cmd "-Dtest=RentalFlowTest" test`.

- [Rental checks](.github/workflows/checks.yml) validates JavaScript and runs Spring integration tests. [Browser checks](backend/login-smoke.cjs) exercise customer and admin flows at mobile and desktop widths, including admin QR rendering.
- [Public site health](.github/workflows/uptime.yml) checks the public pages, API health and a nonempty catalog hourly. See [recent runs](https://github.com/OmmPrakash-07/Bike-Rental/actions).
- For a release, check [API health](https://bike-rental-backend-ew5g.onrender.com/api/health) and the [catalog](https://bike-rental-backend-ew5g.onrender.com/api/bikes). Test authenticated sessions and notification delivery separately.

## API reference

The API runs at [https://bike-rental-backend-ew5g.onrender.com](https://bike-rental-backend-ew5g.onrender.com)

### Health

```http
GET /api/health
```

### Customer Authentication

```http
POST /api/user-auth/signup
POST /api/user-auth/verify-email
POST /api/user-auth/resend-email-otp
POST /api/user-auth/login
POST /api/user-auth/forgot-password
POST /api/user-auth/reset-password
```

### User Profile

```http
GET /api/users/me
```

Send the customer token in the request header.

```http
Authorization: Bearer <USER_JWT>
```

### Vehicles

```http
GET    /api/bikes
GET    /api/bikes/{id}
GET    /api/bikes/{id}/photo
POST   /api/bikes/upload
POST   /api/bikes
PUT    /api/bikes/{id}
DELETE /api/bikes/{id}
```

Vehicle browsing is public. Vehicle management is admin-protected.

### Bookings

```http
POST /api/bookings
GET  /api/bookings/my
GET  /api/bookings/{id}
GET  /api/bookings
PUT  /api/bookings/{id}/approve
PUT  /api/bookings/{id}/reject
PUT  /api/bookings/{id}/reschedule\nPUT  /api/bookings/{id}/cancel  (owner, pending only)
PUT  /api/bookings/{id}/paid    (admin, approved pickup only)
```

Customer booking routes use authenticated ownership.

### Sessions and alerts

```http
GET  /api/access/history
POST /api/access/revoke
GET  /api/access/admin/status
POST /api/access/admin/setup
POST /api/access/admin/confirm
GET  /api/push/key
POST /api/push/device
```

## Production deployment

1. **TiDB Cloud** — Create a MySQL-compatible instance and a `bike_rental` database. The [Render profile](backend/src/main/resources/application-render.properties) uses `sslMode=VERIFY_IDENTITY` and a maximum pool size of four.
2. **Render** — Use [render.yaml](render.yaml) for a new service or configure a Docker web service with `backend` as the root and [Dockerfile](backend/Dockerfile) as the build file. Set the environment variables above. Set Cloudinary credentials for hosted uploads or use the database fallback.
3. **Vercel** — Serve the [frontend](frontend/) directory. Set the API base URL without a trailing `/api`. Match the deployed frontend origin in the backend CORS settings.
4. **Verify** — Check the health endpoint, load the catalog and open a vehicle. Use the returned `imageUrl` directly for HTTPS images or resolve relative paths against the API origin.

At migration time Vercel tracked `main` and Render tracked `render-migration`. Check both deployment branches before releasing backend changes.

<details>
<summary>Photo storage, migration and backup checklist</summary>

## Vehicle photos

| Source | How the application serves the image |
| --- | --- |
| Recovered inventory | [RecoveredPhotoController](backend/src/main/java/bikerental/controller/RecoveredPhotoController.java) serves the original bytes from TiDB at `GET /api/bikes/{id}/photo` when the bike links to that path. |
| New uploads on Render | The admin submits a multipart `file` to `POST /api/bikes/upload`. The API tries Cloudinary first. If the provider is unavailable, it stores the image in TiDB and returns a relative path. |
| Local development | Without Cloudinary, new photos are saved in the local database. |

The API serves fallback photos at `/uploads/catalog/{uuid}`. Include `catalog_photo` in database backups. The frontend expects a full HTTPS URL or a relative upload key and prefixes relative keys with `uploads/`. A successful upload alone does not prove that Cloudinary is configured.

The archive table `railway_photo_archive` came from the one-time migration. Hibernate does not populate it on a new installation. Back it up alongside the vehicle records if you move the production database. Do not commit backups, photos from customer records or secrets.

## Deployment and recovery history

The frontend runs on **Vercel** and calls a **Dockerized Spring Boot API on Render**. **TiDB Cloud Starter** stores the application data and recovered photos. Railway was the migration source.

- The live catalog displayed all **20 original vehicles and 20 original photos** after the 10 demo listings were removed. The availability flags were restored from the saved Railway inventory. Current availability also depends on reservations.
- Four linked bookings remained after nine unlinked records were archived. A separate TiDB restore matched the original counts and booking checksum before cleanup.
- A fresh clone starts with an empty catalog. The repository contains no production database dump or customer credentials.

### Recovery checklist

In TiDB Cloud, check the latest successful backup for the production instance. Restore to a separate target, keeping production untouched. Disable outbound mail and automated seed jobs on the test deployment. Compare table counts and sample vehicle photos, booking ownership, statuses and payment timestamps with the source snapshot. Include both photo tables and the legacy ID mappings. Back up Cloudinary assets separately. Record the restore time and results, and keep any exported customer data out of Git.

</details>
