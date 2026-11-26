# Hospital Management Demo

This project contains:

- Static hospital website pages in the root folder
- Java backend in `backend/HospitalBackend.java`
- MySQL persistence for users, doctors, daily availability, appointments, and payments

## MySQL setup

Install and start MySQL Server, then create the database and a dedicated application user using MySQL Workbench or the MySQL command line:

```sql
CREATE DATABASE hospital_management CHARACTER SET utf8mb4;
CREATE USER 'hospital_app'@'localhost' IDENTIFIED BY 'REPLACE_WITH_A_STRONG_PASSWORD';
GRANT ALL PRIVILEGES ON hospital_management.* TO 'hospital_app'@'localhost';
```

Configure the connection for the backend. In PowerShell, set the values before launching:

```powershell
$env:HOSPITAL_DB_URL = "jdbc:mysql://localhost:3306/hospital_management?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
$env:HOSPITAL_DB_USER = "hospital_app"
$env:HOSPITAL_DB_PASSWORD = "your database password"
.\run_backend.bat
```

Alternatively, create a local `mysql.env.bat` file in the project folder (it is loaded by the launcher). Use quoted `set` syntax, especially for the JDBC URL because its `&` characters are special in Windows batch files:

```bat
@echo off
set "HOSPITAL_DB_URL=jdbc:mysql://localhost:3306/hospital_management?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
set "HOSPITAL_DB_USER=hospital_app"
set "HOSPITAL_DB_PASSWORD=your database password"
```

Do not commit this file or put real credentials in source control. The `hospital_management` database must exist before startup, and the configured user must have permission to create tables. On startup, the backend creates its tables and inserts demo accounts only when they are missing.

On the first startup, existing doctor availability from `data/doctors.properties` and existing appointments/payments from `data/management.properties` are imported if their MySQL tables are empty. After that, MySQL is the source of truth; those legacy property files are not updated.

## Run the Java backend

The Windows launcher builds the backend and starts it:

```text
run_backend.bat
```

Maven downloads MySQL Connector/J on the first build. Keep the backend window open while using the login, registration, and management features. If the database cannot be reached or configured, startup stops with an explicit error; the application does not silently switch to files or in-memory persistence.

The server runs at:

```text
http://localhost:8081
```

Open that address in a browser to use the website. The backend serves the public pages and API from the same origin, so the website also works when reached through the server's hostname or domain.

## Available backend APIs

- POST /api/register
- POST /api/login
- POST /api/forgot-password
- POST /api/reset-password
- GET /api/appointments
- POST /api/appointments/create
- POST /api/management (administrator session required)
- POST /api/billing (staff or administrator session required)
- GET /api/doctors?date=YYYY-MM-DD
- POST /api/doctors/manage (administrator session required)
- GET /api/site-content
- POST /api/site-content/payment-account (administrator session required)
- POST /api/site-content/manage (administrator session required)

Staff and doctor registrations are saved as pending and cannot sign in until an administrator approves them from the Administration view. Rejecting a pending registration permanently deletes that login account so the person can register again. Previously rejected staff and doctor accounts are deleted at startup. On the first startup with account cleanup enabled, all existing non-admin user accounts are removed; existing administrator accounts are retained. The demo administrator account is seeded if it does not exist. New registrations are not affected by this one-time cleanup.

Appointment requests remain pending until an administrator selects **Approve + email patient** in **Appointments**. Approval sends the patient an email with the consultation fee and payment options. UPI instructions include a QR attachment when the beneficiary name and UPI ID are configured; bank details are included when all bank fields are configured, and cash/card can be paid at the hospital. Administrators manage these details in **Website Content → Appointment payment receiving details**. If SMTP is missing or sending fails, approval is not saved; configure SMTP and try again. A **Resend approval email** button is available for approved appointments.

Receiving-account details are not included in the public website-content response; only an authenticated administrator can read or edit them.

Configure SMTP with environment variables before starting the backend. The launcher optionally loads a local `smtp.env.bat` file:

```bat
@echo off
set "HOSPITAL_SMTP_HOST=smtp.gmail.com"
set "HOSPITAL_SMTP_PORT=587"
set "HOSPITAL_SMTP_USER=your-sender@gmail.com"
set "HOSPITAL_SMTP_PASSWORD=your-provider-app-password"
set "HOSPITAL_SMTP_FROM=your-sender@gmail.com"
```

For Gmail, use an app password rather than your normal account password. Keep this local file out of source control and never put real SMTP credentials in the source code. SMTP uses authenticated STARTTLS on port 587 by default. Transfers are not verified automatically and are not counted as received revenue; staff or administrators must confirm and record actual payments separately. The configured UPI ID is initially `9569865344@ibl`; verify the beneficiary and receiving account in the admin dashboard before accepting payments.

## Demo credentials

The backend seeds the following demo administrator account if it does not already exist:

- admin01 / admin123

## Doctor directory and availability

Sign in as the administrator (for example, `admin@medical.com` / `admin123`) and open **Our Doctors** to add or remove doctors. When adding a doctor, enter the consultation fee and choose the doctor's image file; PNG, JPEG, or GIF images up to 5 MB are accepted. Uploaded images are saved under `data/doctor-photos`, while MySQL stores the image path and fee. The fee and photo are used in the doctor directory, appointment booking, and appointment records. Select a date and mark each doctor present or absent for that day; newly added doctors are marked present on the selected date. Patients can select a booking date and choose from doctors marked present on that date. The directory, fees, photos, and daily availability are saved across backend restarts.

Only a signed-in administrator can manage administrator accounts. In the **Our Doctors** admin panel, use **Create Administrator Account** to add an account, **Administrator Accounts** to list existing accounts, **Save changes** to update a name/email or optional password, and **Delete** to remove an account. Public registration cannot grant admin access. The current administrator cannot delete their own account, so at least one administrator remains. Deleting an account also revokes its active sessions. In **Administration**, approved staff and doctor accounts can be deactivated when someone leaves or reactivated if access is restored. Deactivation blocks future logins and revokes active sessions while retaining the account and related records. User passwords are stored as salted PBKDF2 hashes.

Administrators can open **Website Content** in the management workspace to update the homepage headline, description, and background image; add or remove text-based specialities; and manage the Latest News cards and images. Uploaded images may be PNG, JPEG, or GIF files up to 5 MB. Website content is stored in MySQL and uploaded images are saved under `data/doctor-photos`.

After an administrator approves a staff registration, staff can sign in and open **Billing**. Enter the patient name and optional patient ID/contact, choose **Consultation / hospital service** or **Pharmacy**, and enter each charge or medicine with quantity and unit price. Save the bill with the amount received now (zero is allowed); staff can later record additional payments against the outstanding balance. Bill line items and payments are stored in the `billing_records`, `billing_items`, and `billing_payments` MySQL tables. This demo does not track pharmacy stock or replace compliant medical/accounting systems.

The admin **Management** dashboard tracks appointment requests and their workflow status, counts completed appointments as patient visits, and includes both appointment payments and billing receipts in daily/seven-day revenue totals. Billing records are managed in **Billing**.

Administrators and staff use a separate dashboard workspace with a sidebar and focused pages. Administrators can switch between Overview, Billing, Appointments, Doctors, and Administration; staff see the Billing workspace. Patient login continues to open the public hospital website.
