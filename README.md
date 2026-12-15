# BikeRental

BikeRental is a full-stack portfolio project for hourly and daily motorcycle and scooter rentals. Customers can compare prices, check availability and request a booking. Administrators manage the fleet and approve or reject requests.

[Browse vehicles](https://bike-rental-phi.vercel.app/vehicles.html) · [Customer account](https://bike-rental-phi.vercel.app/account.html) · [Admin login](https://bike-rental-phi.vercel.app/login.html) · [Catalog API](https://bike-rental-backend-ew5g.onrender.com/api/bikes) · [Health check](https://bike-rental-backend-ew5g.onrender.com/api/health)

![BikeRental homepage](docs/screenshots/homepage.jpg)

## Try the demo

Open the [fleet](https://bike-rental-phi.vercel.app/vehicles.html), filter by fuel and compare up to three rides. Sign in to request a pickup. A pending request reserves that time until cancellation or a decision by the shop. Payment takes place at pickup. The contact details are examples.

![Motorcycles with hourly and daily rates](docs/screenshots/fleet.jpg)

## Rental operations

- **My Bookings** opens from the help card. Apply one coupon in the booking form before submitting. The server recalculates the total and validates the code on the request date in Asia/Kolkata.
- **Admin → Coupons** creates or updates reusable percentage codes (1–99%, valid through the selected date in India). No discount is active by default. Disable codes to stop new redemptions.
- **Admin → Vehicle maintenance** pauses new requests until an administrator finishes maintenance. Active or future pending and approved reservations block the change.
- **Download payments** exports an Excel workbook for the selected pickup period, including collected amounts and discounts. The report excludes unpaid bookings.
- Only requests created after the notification feature launched qualify for email notifications. Approval queues confirmation for an active verified account. A reminder is scheduled in the two hours before pickup if confirmation went out earlier. No historical email backfill.
- The scheduler checks every minute while the API is running. A sleeping service can delay or miss notices. Check booking notice stages FAILED and SENDING before any manual retry, since a provider timeout may follow successful delivery.

## Customer tools

- Save favourites on the current browser and use **Saved** to filter the fleet. Select up to three rides and open **Compare** to see rates, fuel, year, rider scores and availability.
- Use the sun or moon in the customer navigation to switch themes. The preference stays on this device.
- In **My Bookings**, download a one-page PDF summary. Only payments recorded by the shop generate a payment receipt. Documents are generated locally after fetching the authenticated booking.
- Owners can review a completed booking or a paid approved ride after its scheduled end in India. Each booking accepts one rating (1–5) and an optional public comment of up to 500 characters. Reviews are stored with the booking and removed if the booking is erased.
- `GET /api/bookings/reviews` returns only the vehicle ID, rating and comment. `POST /api/bookings/{id}/review` requires the booking owner's customer token.

## Deployment and recovery history

The frontend runs on **Vercel** and calls a **Dockerized Spring Boot API on Render**. **TiDB Cloud Starter** stores the application data and recovered photos. Railway was the migration source.

- The live catalog displayed all **20 original vehicles and 20 original photos** after the 10 demo listings were removed. The availability flags were restored from the saved Railway inventory. Current availability also depends on reservations.
- Four linked bookings remained after nine unlinked records were archived. A separate TiDB restore matched the original counts and booking checksum before cleanup.
- A fresh clone starts with an empty catalog. The repository contains no production database dump or customer credentials.

## How it works

```mermaid
flowchart TD
    A[Customer or administrator] --> B[Vercel · HTML, CSS and JavaScript]
    B -->|HTTPS| C[Render · Spring Boot API]
    C -->|MySQL over TLS| D[TiDB Cloud · Singapore]
    D --> E[Accounts, vehicles and bookings]
    D --> F[Recovered vehicle photos]
    C -->|Verification, recovery and booking notices| G[Brevo]
    C -->|New admin uploads| H[Cloudinary]
    C -->|Optional specification lookup| I[Gemini]
```

| Component | Implementation |
| --- | --- |
| Frontend | HTML5, CSS3, vanilla JavaScript, Fetch API and Canvas |
| Backend | Java 17, Spring Boot 4.0.5, Spring Web MVC, Spring Data JPA and Hibernate |
| Authentication | Spring Security, JWT, BCrypt and email OTP verification |
| Database | MySQL locally and MySQL-compatible TiDB Cloud in production |
| Build and hosting | Maven Wrapper, multi-stage Docker build, Render and Vercel |

### Core data model

The diagram shows application relationships and selected Java fields. A booking keeps the agreed price and any discount even if the catalog changes.

```mermaid
erDiagram
    UserAccount ||--o{ Booking : requests
    Bike ||--o{ Booking : reserves
    Coupon o|--o{ Booking : discounts
    UserAccount {
        Long id PK
        String email
        Boolean emailVerified
        Long sessionVersion
    }
    Booking {
        Long id PK
        Long userId
        Long bikeId
        String status
        LocalDateTime startDateTime
        LocalDateTime endDateTime
        String couponCode
        Double discountAmount
        double totalAmount
        LocalDateTime paidAt
        Integer rideRating
    }
    Bike {
        Long id PK
        String name
        double pricePerDay
        Double pricePerHour
        Boolean maintenance
    }
    Coupon {
        String code PK
        Integer percentOff
        LocalDate expiresOn
        boolean enabled
    }
```

### Customer and admin workflows

- **Browse** by vehicle type or fuel, search by name and sort by price or availability. Each detail page shows hourly and daily rates, a photo and available specifications.
- **Verify an account** with a six-digit email code. The defaults are five minutes to expiry, a 60-second resend interval and five incorrect attempts.
- **Request a rental** by choosing a pickup date and duration. The backend checks operational availability and conflicting reservations. Customers can access their own bookings using their signed-in account.
- **Manage the fleet** by adding vehicles, editing prices and specifications, changing availability and reviewing booking requests. Admins can review AI-assisted specifications before saving them.

### Rental rules

The operating window is 8 AM to 10 PM in India. An hourly rental that runs past closing holds the vehicle overnight and carries a minimum charge of 12 hours. For example, a three-hour request starting at 8 PM crosses closing time. The 12-hour minimum applies.

The homepage displays long-ride offers for 7, 15 and 30 days. Customers pay at pickup. There is no online charge, deposit or automatic refund.

### Account recovery and rental management

- Choose **Forgot password?** on the login screen. A verified account can receive a six-digit reset code by email. The default expiry is five minutes. Request another after one minute. A successful reset invalidates prior customer sessions.
- **My Bookings** lets customers cancel their own pending requests. Cancellation releases the slot. Approval, rejection and cancellation lock the same booking to avoid conflicting outcomes.
- After collecting the full amount in person, an admin can select **Mark paid** once on an approved pickup booking. This records the payment only. Older bookings with unknown payment history remain separate.
- The dashboard groups requests by pickup date. It shows recorded payments, approved amounts due, booking status counts and the most frequently approved vehicle.
- Replace the labeled demo contact details on the vehicles page with verified business information before directing customers to the shop.

## Vehicle photos

| Source | How the application serves the image |
| --- | --- |
| Recovered inventory | [RecoveredPhotoController](backend/src/main/java/bikerental/controller/RecoveredPhotoController.java) serves the original bytes from TiDB at `GET /api/bikes/{id}/photo` when the bike links to that path. |
| New uploads on Render | The admin submits a multipart `file` to `POST /api/bikes/upload`. The API tries Cloudinary first. If the provider is unavailable, it stores the image in TiDB and returns a relative path. |
| Local development | Without Cloudinary, new photos are saved in the local database. |

The API serves fallback photos at `/uploads/catalog/{uuid}`. Include `catalog_photo` in database backups. The frontend expects a full HTTPS URL or a relative upload key and prefixes relative keys with `uploads/`. A successful upload alone does not prove that Cloudinary is configured.

The archive table `railway_photo_archive` came from the one-time migration. Hibernate does not populate it on a new installation. Back it up alongside the vehicle records if you move the production database. Do not commit backups, photos from customer records or secrets.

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

## Production deployment

1. **TiDB Cloud** — Create a MySQL-compatible instance and a `bike_rental` database. The [Render profile](backend/src/main/resources/application-render.properties) uses `sslMode=VERIFY_IDENTITY` and a maximum pool size of four.
2. **Render** — Use [render.yaml](render.yaml) for a new service or configure a Docker web service with `backend` as the root and [Dockerfile](backend/Dockerfile) as the build file. Set the environment variables above. Set Cloudinary credentials for hosted uploads or use the database fallback.
3. **Vercel** — Serve the [frontend](frontend/) directory. Set the API base URL without a trailing `/api`. Match the deployed frontend origin in the backend CORS settings.
4. **Verify** — Check the health endpoint, load the catalog and open a vehicle. Use the returned `imageUrl` directly for HTTPS images or resolve relative paths against the API origin.

At migration time Vercel tracked `main` and Render tracked `render-migration`. Check both deployment branches before releasing backend changes.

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
PUT  /api/bookings/{id}/cancel  (owner, pending only)
PUT  /api/bookings/{id}/paid    (admin, approved pickup only)
```

Customer booking routes use authenticated ownership.


## Automated checks

[Rental checks](.github/workflows/checks.yml) runs on pushes to main and the phase3-web-check branch, pull requests to main and manual runs. It checks JavaScript syntax and runs the Spring integration suite. Chrome exercises both roles at 375 and 1366 pixels against temporary accounts. Main also checks the public deployment. [See the nine passing tests and smoke check](https://github.com/OmmPrakash-07/Bike-Rental/actions/runs/49643094630).

[Public site health](.github/workflows/uptime.yml) runs hourly at minute 23 UTC and on manual dispatch. It checks two pages, the API health endpoint and a nonempty catalog with vehicle IDs. A failure appears in [Actions](https://github.com/OmmPrakash-07/Bike-Rental/actions). These checks do not measure email delivery or authenticated production sessions.

The API limits login and OTP requests per identifier and action in one-minute windows. Counters reset on restart and apply per server instance. Password reset invalidates existing customer sessions through a stored session version.

## Testing and remaining work

Run `sh mvnw test` or `.\mvnw.cmd test` from `backend` with a separate test database. The Docker build runs `RentalFlowTest` against isolated H2 in MySQL compatibility mode. The suite uses HTTP requests, test accounts and a simulated email sender.

- [x] Confirm the production frontend uses Render and the API connects to TiDB.
- [x] Verify all 20 recovered photos load and no demo listings remain.
- [x] Exercise admin login, upload fallback, OTP verification and customer login in the isolated suite.
- [x] Confirm an OTP reached the test inbox and a temporary Cloudinary image uploaded and was deleted.
- [x] Verify signup, password reset, sign-in, booking and pending cancellation in a rolled-back transaction on TiDB. The service test supplied codes in memory and verified that no test customer or booking remained.
- [x] Confirm a successful TiDB snapshot dated 13 December 2026 at 18:00 UTC. This snapshot predates the new payment and session fields.
- [x] Test overlapping and adjacent bookings, overnight billing and customer isolation using test accounts.
- [x] Test pending cancellation, slot reuse, payment recording, password reset and session revocation.
- [x] Compare an isolated restore with the pre-cleanup database using record counts and a booking checksum.
- [ ] Repeat the restore drill after material schema changes.

### Recovery checklist

In TiDB Cloud, check the latest successful backup for the production instance. Restore to a separate target, keeping production untouched. Disable outbound mail and automated seed jobs on the test deployment. Compare table counts and sample vehicle photos, booking ownership, statuses and payment timestamps with the source snapshot. Include both photo tables and the legacy ID mappings. Back up Cloudinary assets separately. Record the restore time and results, and keep any exported customer data out of Git.
