import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.common.BitMatrix;
import jakarta.activation.DataHandler;
import jakarta.mail.Authenticator;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.PasswordAuthentication;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.util.ByteArrayDataSource;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.net.URLEncoder;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

public class HospitalBackend {
    private static final int PORT = Integer.parseInt(System.getenv().getOrDefault("HOSPITAL_PORT", "8081"));
    private static final String DEFAULT_DATABASE_URL =
            "jdbc:mysql://localhost:3306/hospital_management?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private static final Map<String, UserAccount> USERS = new ConcurrentHashMap<>();
    private static final Map<String, SessionInfo> SESSIONS = new ConcurrentHashMap<>();
    private static final List<Map<String, Object>> APPOINTMENTS = new CopyOnWriteArrayList<>();
    private static final List<Map<String, Object>> PAYMENTS = new CopyOnWriteArrayList<>();
    private static final Map<String, ResetRequest> RESET_REQUESTS = new ConcurrentHashMap<>();
    private static final Map<String, DoctorRecord> DOCTORS = new ConcurrentHashMap<>();
    private static final Path DOCTORS_FILE = Paths.get("data", "doctors.properties");
    private static final Path MANAGEMENT_FILE = Paths.get("data", "management.properties");
    private static final Path DOCTOR_PHOTOS_DIR = Paths.get("data", "doctor-photos");
    private static final Set<String> WEBSITE_FILES = Set.of(
            "home.html",
            "login.html",
            "otp-reset.html",
            "style.css",
            "logo.jpeg",
            "dentist-profile.jpeg");
    private static final Set<String> BUILT_IN_DOCTOR_IDS = Set.of(
            "doctor-john-smith",
            "doctor-kk-dubey",
            "doctor-aliza",
            "doctor-s-raj",
            "doctor-neha-singh");

    public static void main(String[] args) throws Exception {
        try {
            initializeDatabase();
            loadUsers();
        } catch (SQLException e) {
            throw new IllegalStateException(
                    "MySQL startup failed. Create the hospital_management database and configure "
                            + "HOSPITAL_DB_URL, HOSPITAL_DB_USER, and HOSPITAL_DB_PASSWORD. Details: "
                            + e.getMessage(),
                    e);
        }
        seedDemoUsers();
        loadDoctors();
        loadManagementData();

        HttpServer server = HttpServer.create(new InetSocketAddress(PORT), 0);
        server.createContext("/api/register", new JsonHandler() {
            @Override
            protected Map<String, String> handleRequest(Map<String, String> body) {
                return registerUser(body);
            }
        });
        server.createContext("/api/login", new JsonHandler() {
            @Override
            protected Map<String, String> handleRequest(Map<String, String> body) {
                return loginUser(body);
            }
        });
        server.createContext("/api/forgot-password", new JsonHandler() {
            @Override
            protected Map<String, String> handleRequest(Map<String, String> body) {
                return requestOtp(body);
            }
        });
        server.createContext("/api/reset-password", new JsonHandler() {
            @Override
            protected Map<String, String> handleRequest(Map<String, String> body) {
                return resetPassword(body);
            }
        });
        server.createContext("/api/appointments", new JsonHandler() {
            @Override
            protected Map<String, String> handleRequest(Map<String, String> body) {
                return getAppointments(body);
            }
        });
        server.createContext("/api/appointments/create", new JsonHandler() {
            @Override
            protected Map<String, String> handleRequest(Map<String, String> body) {
                return createAppointment(body);
            }
        });
        server.createContext("/api/management", new JsonHandler() {
            @Override
            protected Map<String, String> handleRequest(Map<String, String> body) {
                return manageSystem(body);
            }
        });
        server.createContext("/api/billing", new JsonHandler() {
            @Override
            protected Map<String, String> handleRequest(Map<String, String> body) {
                return manageBilling(body);
            }
        });
        server.createContext("/api/doctors/manage", new JsonHandler() {
            @Override
            protected Map<String, String> handleRequest(Map<String, String> body) {
                return manageDoctors(body);
            }
        });
        server.createContext("/api/doctors", new JsonHandler() {
            @Override
            protected Map<String, String> handleRequest(Map<String, String> body) {
                return getDoctors(body);
            }
        });
        server.createContext("/api/site-content", new JsonHandler() {
            @Override
            protected Map<String, String> handleRequest(Map<String, String> body) {
                return getSiteContent();
            }
        });
        server.createContext("/api/site-content/payment-account", new JsonHandler() {
            @Override
            protected Map<String, String> handleRequest(Map<String, String> body) {
                return getPaymentAccount(body);
            }
        });
        server.createContext("/api/site-content/manage", new JsonHandler() {
            @Override
            protected Map<String, String> handleRequest(Map<String, String> body) {
                return manageSiteContent(body);
            }
        });

        server.createContext("/", HospitalBackend::serveWebsite);

        server.setExecutor(Executors.newFixedThreadPool(4));
        server.start();

        System.out.println("Hospital Java backend started on http://localhost:" + PORT);
    }

    private static void serveWebsite(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        if ("OPTIONS".equalsIgnoreCase(method)) {
            sendJson(exchange, 200, "{}");
            return;
        }
        if (!"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) {
            sendText(exchange, 405, "Method not allowed");
            return;
        }

        String requestPath = exchange.getRequestURI().getPath();
        String relativePath = "/".equals(requestPath) ? "login.html" : requestPath.substring(1);
        boolean doctorPhoto = relativePath.matches(
                "data/doctor-photos/[A-Za-z0-9._-]+\\.(?:png|jpe?g|gif)");
        if (!WEBSITE_FILES.contains(relativePath) && !doctorPhoto) {
            sendText(exchange, 404, "Not found");
            return;
        }

        Path websiteRoot = Paths.get(".").toAbsolutePath().normalize();
        Path requestedFile = websiteRoot.resolve(relativePath).normalize();
        if (!requestedFile.startsWith(websiteRoot) || !Files.isRegularFile(requestedFile)) {
            sendText(exchange, 404, "Not found");
            return;
        }

        Path realRoot = websiteRoot.toRealPath();
        Path realFile = requestedFile.toRealPath();
        if (!realFile.startsWith(realRoot)) {
            sendText(exchange, 404, "Not found");
            return;
        }

        byte[] content = Files.readAllBytes(realFile);
        exchange.getResponseHeaders().set("Content-Type", contentTypeFor(relativePath));
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(200, "HEAD".equalsIgnoreCase(method) ? -1 : content.length);
        if (!"HEAD".equalsIgnoreCase(method)) {
            try (OutputStream output = exchange.getResponseBody()) {
                output.write(content);
            }
        } else {
            exchange.close();
        }
    }

    private static String contentTypeFor(String path) {
        String lowerPath = path.toLowerCase();
        if (lowerPath.endsWith(".html")) {
            return "text/html; charset=UTF-8";
        }
        if (lowerPath.endsWith(".css")) {
            return "text/css; charset=UTF-8";
        }
        if (lowerPath.endsWith(".png")) {
            return "image/png";
        }
        if (lowerPath.endsWith(".gif")) {
            return "image/gif";
        }
        if (lowerPath.endsWith(".jpg") || lowerPath.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        return "application/octet-stream";
    }

    private static void sendText(HttpExchange exchange, int status, String text) throws IOException {
        byte[] content = text.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(status, content.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(content);
        }
    }

    private static final class SessionInfo {
        private final String userId;
        private final String role;

        SessionInfo(String userId, String role) {
            this.userId = userId;
            this.role = role.toLowerCase();
        }
    }

    private static void removePreviouslyRejectedRegistrations(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM users WHERE role IN ('staff', 'doctor') AND approval_status = 'rejected'")) {
            statement.executeUpdate();
        }
    }

    private static void seedDemoUsers() {
        seedDemoUser(new UserAccount("admin01", "Admin User", "admin@medical.com", "9876543210", hashPassword("admin123"), "admin"));
    }

    private static void seedDemoUser(UserAccount account) {
        if (USERS.containsKey(userKey(account.role, account.userId))) {
            return;
        }
        try (Connection connection = getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "INSERT IGNORE INTO users "
                             + "(user_id, role, name, email, phone, password_hash, approval_status) "
                             + "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, account.userId);
            statement.setString(2, account.role.toLowerCase());
            statement.setString(3, account.name);
            statement.setString(4, account.email);
            statement.setString(5, account.phone);
            statement.setString(6, account.password);
            statement.setString(7, account.approvalStatus);
            if (statement.executeUpdate() == 1) {
                addUser(account);
            }
        } catch (SQLException e) {
            throw databaseFailure("Unable to seed demo accounts", e);
        }
    }

    private static void loadUsers() throws SQLException {
        try (Connection connection = getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT user_id, name, email, phone, password_hash, role, approval_status FROM users");
             ResultSet result = statement.executeQuery()) {
            while (result.next()) {
                addUser(new UserAccount(
                        result.getString("user_id"),
                        result.getString("name"),
                        result.getString("email"),
                        result.getString("phone"),
                        result.getString("password_hash"),
                        result.getString("role"),
                        result.getString("approval_status")));
            }
        }
    }

    private static void addUser(UserAccount account) {
        USERS.put(account.role.toLowerCase() + ":" + account.userId.toLowerCase(), account);
    }

    private static Map<String, String> registerUser(Map<String, String> body) {
        String userId = trimmedValue(body.get("userId"));
        String name = trimmedValue(body.get("name"));
        String email = trimmedValue(body.get("email"));
        String phone = normalizePhone(trimmedValue(body.get("phone")));
        String password = trimmedValue(body.get("password"));
        String role = trimmedValue(body.get("role"));

        if (userId.isEmpty() || name.isEmpty() || email.isEmpty() || password.isEmpty() || role.isEmpty()) {
            return jsonError("Please fill in all registration fields.");
        }

        if (!"staff".equalsIgnoreCase(role)
                && !"doctor".equalsIgnoreCase(role)
                && !"patient".equalsIgnoreCase(role)) {
            return jsonError("Administrator accounts cannot be created through public registration.");
        }

        if (password.length() < 6) {
            return jsonError("Password must be at least 6 characters.");
        }

        UserAccount user;
        synchronized (USERS) {
            for (UserAccount existing : USERS.values()) {
                if (existing.role.equalsIgnoreCase(role) && (
                        existing.userId.equalsIgnoreCase(userId)
                                || existing.email.equalsIgnoreCase(email)
                                || (!phone.isEmpty() && !existing.phone.isEmpty() && existing.phone.equals(phone))
                )) {
                    return jsonError("This user ID, email, or phone number is already registered for this role.");
                }
            }

            try {
                String approvalStatus = "patient".equalsIgnoreCase(role) ? "approved" : "pending";
                user = new UserAccount(userId, name, email, phone, hashPassword(password), role, approvalStatus);
                insertUser(user);
            } catch (SQLException e) {
                return jsonError("Unable to save the account: " + e.getMessage());
            }
            addUser(user);
        }

        Map<String, String> response = new HashMap<>();
        response.put("success", "true");
        response.put("message", "patient".equalsIgnoreCase(role)
                ? "Account created successfully. You can now log in."
                : "Your approval request has been sent to the admin. You can log in after the admin approves your account.");
        response.put("userId", user.userId);
        response.put("role", user.role);
        return response;
    }

    private static Map<String, String> loginUser(Map<String, String> body) {
        String userId = trimmedValue(body.get("userId"));
        String password = trimmedValue(body.get("password"));
        String role = trimmedValue(body.get("role"));

        if (userId.isEmpty() || password.isEmpty() || role.isEmpty()) {
            return jsonError("User ID, password, and role are required.");
        }

        UserAccount user = null;
        for (UserAccount account : USERS.values()) {
            if (account.role.equalsIgnoreCase(role)
                    && (account.userId.equalsIgnoreCase(userId) || account.email.equalsIgnoreCase(userId))) {
                user = account;
                break;
            }
        }
        if (user == null || !verifyPassword(password, user.password)) {
            return jsonError("Incorrect user ID or password for this role.");
        }
        if (!"approved".equalsIgnoreCase(user.approvalStatus)) {
            if ("rejected".equalsIgnoreCase(user.approvalStatus)) {
                return jsonError("Your registration was rejected by the administrator. Please contact the hospital administrator.");
            }
            if ("inactive".equalsIgnoreCase(user.approvalStatus)) {
                return jsonError("Your account is inactive. Please contact the hospital administrator.");
            }
            return jsonError("Your account is pending administrator approval. You can log in after it is approved.");
        }

        Map<String, String> response = new HashMap<>();
        response.put("success", "true");
        response.put("userId", user.userId);
        response.put("name", user.name);
        response.put("email", user.email);
        response.put("role", user.role);
        String sessionToken = UUID.randomUUID().toString();
        SESSIONS.put(sessionToken, new SessionInfo(user.userId, user.role));
        response.put("sessionToken", sessionToken);
        response.put("message", "Login successful.");
        return response;
    }

    private static Map<String, String> requestOtp(Map<String, String> body) {
        String name = trimmedValue(body.get("name"));
        String phone = normalizePhone(trimmedValue(body.get("phone")));
        String email = trimmedValue(body.get("email"));
        String fallbackIdentifier = trimmedValue(body.get("phoneOrEmail"));
        String role = trimmedValue(body.get("role"));

        if (name.isEmpty() || role.isEmpty()) {
            return jsonError("Name and role are required.");
        }

        if (phone.isEmpty() && email.isEmpty() && !fallbackIdentifier.isEmpty()) {
            if (fallbackIdentifier.contains("@")) {
                email = fallbackIdentifier.toLowerCase();
            } else {
                phone = normalizePhone(fallbackIdentifier);
            }
        }

        if (phone.isEmpty() && email.isEmpty()) {
            return jsonError("Please provide a mobile number or email address.");
        }

        UserAccount user = null;
        for (UserAccount account : USERS.values()) {
            if (!account.role.equalsIgnoreCase(role) || !account.name.equalsIgnoreCase(name)) {
                continue;
            }

            boolean matchesPhone = !phone.isEmpty() && account.phone.equals(phone);
            boolean matchesEmail = !email.isEmpty() && account.email.equalsIgnoreCase(email);
            if (matchesPhone || matchesEmail) {
                user = account;
                break;
            }
        }

        String targetPhone = !phone.isEmpty() ? phone : (user != null ? user.phone : "");
        String targetEmail = !email.isEmpty() ? email : (user != null ? user.email : "");
        String otp = String.format("%06d", (int) (Math.random() * 900000 + 100000));
        String resetKey = (targetPhone.isEmpty() ? targetEmail : targetPhone) + ":" + role.toLowerCase();

        ResetRequest request = new ResetRequest(
                user != null ? user.userId : "",
                role,
                name,
                targetPhone,
                targetEmail,
                otp,
                System.currentTimeMillis() + 5 * 60 * 1000L
        );
        RESET_REQUESTS.put(resetKey, request);

        String smsMessage = !targetPhone.isEmpty() ? sendOtpSms(targetPhone, otp) : "OTP generated for " + targetEmail + ". Your verification code is " + otp + ". Use it within 5 minutes.";

        Map<String, String> response = new HashMap<>();
        response.put("success", "true");
        response.put("message", smsMessage != null ? smsMessage : "OTP generated for " + targetPhone + ". Your verification code is " + otp + ". Use it within 5 minutes.");
        response.put("otp", otp);
        response.put("userId", user != null ? user.userId : "");
        response.put("phone", targetPhone);
        response.put("email", targetEmail);
        return response;
    }

    private static String sendOtpSms(String phoneNumber, String otp) {
        String accountSid = System.getenv("TWILIO_ACCOUNT_SID");
        String authToken = System.getenv("TWILIO_AUTH_TOKEN");
        String fromNumber = System.getenv("TWILIO_FROM_NUMBER");

        if (accountSid == null || accountSid.isBlank() || authToken == null || authToken.isBlank() || fromNumber == null || fromNumber.isBlank()) {
            System.out.println("Twilio SMS not configured. OTP generated for testing only: " + otp + " to " + phoneNumber);
            return "OTP sent to " + phoneNumber + ". Your verification code is " + otp + ". Use it within 5 minutes.";
        }

        try {
            String formattedTo = toE164(phoneNumber);
            if (formattedTo.isEmpty()) {
                return "OTP generated. Phone number is missing for SMS delivery. Use code " + otp + " for verification while the number is corrected.";
            }

            String bodyText = "Your OTP for THE SARAYU HOSPITAL is " + otp + ". Use it within 5 minutes.";
            String encodedTo = URLEncoder.encode(formattedTo, StandardCharsets.UTF_8.name());
            String encodedFrom = URLEncoder.encode(fromNumber, StandardCharsets.UTF_8.name());
            String encodedBody = URLEncoder.encode(bodyText, StandardCharsets.UTF_8.name());

            String urlString = "https://api.twilio.com/2010-04-01/Accounts/" + accountSid + "/Messages.json";
            URL url = new URL(urlString);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Authorization", "Basic " + Base64.getEncoder().encodeToString((accountSid + ":" + authToken).getBytes(StandardCharsets.UTF_8)));
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");

            String payload = "To=" + encodedTo + "&From=" + encodedFrom + "&Body=" + encodedBody;
            try (OutputStream os = connection.getOutputStream()) {
                os.write(payload.getBytes(StandardCharsets.UTF_8));
            }

            int code = connection.getResponseCode();
            if (code >= 200 && code < 300) {
                System.out.println("Twilio SMS sent successfully to " + formattedTo + " with OTP " + otp);
                return "OTP sent successfully to " + formattedTo + ". Your verification code is " + otp + ". Use it within 5 minutes.";
            }

            String errorPayload = readStream(connection.getErrorStream());
            System.err.println("Twilio SMS failed. HTTP " + code + ": " + errorPayload);
            return "OTP generated. SMS provider rejected the request. Use code " + otp + " for verification while the provider is being configured.";
        } catch (Exception e) {
            System.err.println("Twilio SMS exception: " + e.getMessage());
            return "OTP generated. SMS provider is not configured yet. Use code " + otp + " for verification while the provider is being configured.";
        }
    }

    private static String readStream(InputStream inputStream) throws IOException {
        if (inputStream == null) {
            return "";
        }

        StringBuilder builder = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                builder.append(line);
            }
        }
        return builder.toString();
    }

    private static Map<String, String> resetPassword(Map<String, String> body) {
        String userId = trimmedValue(body.get("userId"));
        String name = trimmedValue(body.get("name"));
        String phone = normalizePhone(trimmedValue(body.get("phone")));
        String email = trimmedValue(body.get("email"));
        String role = trimmedValue(body.get("role"));
        String otp = trimmedValue(body.get("otp"));
        String password = trimmedValue(body.get("password"));

        if ((name.isEmpty() || role.isEmpty() || otp.isEmpty() || password.isEmpty()) || (phone.isEmpty() && email.isEmpty())) {
            return jsonError("Please complete all reset password fields.");
        }

        if (password.length() < 6) {
            return jsonError("New password must be at least 6 characters.");
        }

        String lookupKey = (!phone.isEmpty() ? phone : email) + ":" + role.toLowerCase();
        ResetRequest request = RESET_REQUESTS.get(lookupKey);
        if (request == null || request.expiry < System.currentTimeMillis()) {
            if (!userId.isEmpty()) {
                request = RESET_REQUESTS.get(userId.toLowerCase() + ":" + role.toLowerCase());
            }
            if (request == null || request.expiry < System.currentTimeMillis()) {
                return jsonError("Your OTP has expired. Please request a new one.");
            }
        }

        boolean phoneMatches = !phone.isEmpty() && request.phone.equals(phone);
        boolean emailMatches = !email.isEmpty() && request.email.equalsIgnoreCase(email);
        if (!request.otp.equals(otp) || (!phoneMatches && !emailMatches) || !request.name.equalsIgnoreCase(name)) {
            return jsonError("Invalid OTP for this account. Please request a new one.");
        }

        UserAccount user = null;
        if (!userId.isEmpty()) {
            user = USERS.get(role.toLowerCase() + ":" + userId.toLowerCase());
        }
        if (user == null) {
            for (UserAccount account : USERS.values()) {
                if (account.role.equalsIgnoreCase(role)
                        && account.name.equalsIgnoreCase(name)
                        && ((phone.isEmpty() && account.email.equalsIgnoreCase(email)) || (!phone.isEmpty() && account.phone.equals(phone)))) {
                    user = account;
                    break;
                }
            }
        }

        if (user == null) {
            String createdUserKey = (!phone.isEmpty() ? phone : email) + ":" + role.toLowerCase();
            RESET_REQUESTS.remove(createdUserKey);
            return jsonError("No matching account found. Please use the number you entered for OTP.");
        }

        String oldPasswordHash = user.password;
        try {
            user.password = hashPassword(password);
            updateUser(user);
        } catch (SQLException e) {
            user.password = oldPasswordHash;
            return jsonError("Unable to save the new password: " + e.getMessage());
        }
        RESET_REQUESTS.remove(lookupKey);
        if (!userId.isEmpty()) {
            RESET_REQUESTS.remove(userId.toLowerCase() + ":" + role.toLowerCase());
        }

        Map<String, String> response = new HashMap<>();
        response.put("success", "true");
        response.put("message", "Password reset successfully. You can now log in.");
        return response;
    }

    private static Map<String, String> getAppointments(Map<String, String> body) {
        String role = trimmedValue(body.get("role"));
        if (role.isEmpty()) {
            return jsonError("Role is required to view appointments.");
        }

        List<Map<String, Object>> visible = new ArrayList<>();
        for (Map<String, Object> appointment : APPOINTMENTS) {
            String ownerRole = String.valueOf(appointment.getOrDefault("role", ""));
            if ("admin".equalsIgnoreCase(role)) {
                visible.add(appointment);
            } else if ("staff".equalsIgnoreCase(role) && ("staff".equalsIgnoreCase(ownerRole) || "admin".equalsIgnoreCase(ownerRole) || "all".equalsIgnoreCase(ownerRole))) {
                visible.add(appointment);
            } else if ("doctor".equalsIgnoreCase(role) && ("doctor".equalsIgnoreCase(ownerRole) || "admin".equalsIgnoreCase(ownerRole) || "all".equalsIgnoreCase(ownerRole))) {
                visible.add(appointment);
            }
        }

        Map<String, String> response = new HashMap<>();
        response.put("success", "true");
        response.put("count", String.valueOf(visible.size()));
        response.put("data", toJsonArray(visible));
        return response;
    }

    private static Map<String, String> createAppointment(Map<String, String> body) {
        String name = trimmedValue(body.get("name"));
        String email = trimmedValue(body.get("email"));
        String mobile = trimmedValue(body.get("mobile"));
        String date = trimmedValue(body.get("date"));
        String time = trimmedValue(body.get("time"));
        String illness = trimmedValue(body.get("illness"));
        String doctorId = trimmedValue(body.get("doctorId"));
        String doctorName = trimmedValue(body.get("doctorName"));
        String message = trimmedValue(body.get("message"));
        String paymentPreference = trimmedValue(body.get("paymentPreference")).toLowerCase();
        if (paymentPreference.isEmpty()) {
            paymentPreference = "pay later";
        }
        if (name.isEmpty() || email.isEmpty() || mobile.isEmpty() || !isValidDate(date) || time.isEmpty() || illness.isEmpty()) {
            return jsonError("Please complete all required appointment fields with a valid date and reason for visit.");
        }
        if (!List.of("pay later", "cash", "upi", "bank transfer", "card").contains(paymentPreference)) {
            return jsonError("Please select a valid appointment payment preference.");
        }
        if (doctorId.isEmpty()) {
            return jsonError("Please select a doctor for this appointment.");
        }
        DoctorRecord doctor = DOCTORS.get(doctorId);
        if (doctor == null) {
            return jsonError("The selected doctor is not available in the hospital directory.");
        }
        if (!Boolean.TRUE.equals(doctor.availability.get(date))) {
            return jsonError("The selected doctor is not available on the chosen date.");
        }
        doctorName = doctor.name;
        String doctorFee = doctor.consultationFee.toPlainString();

        Map<String, Object> appointment = new HashMap<>();
        appointment.put("id", UUID.randomUUID().toString());
        appointment.put("name", name);
        appointment.put("email", email);
        appointment.put("mobile", mobile);
        appointment.put("date", date);
        appointment.put("time", time);
        appointment.put("message", message.isEmpty() ? "Consultation for " + illness : message);
        appointment.put("doctorId", doctorId);
        appointment.put("doctorName", doctorName);
        appointment.put("doctorFee", doctorFee);
        appointment.put("paymentPreference", paymentPreference);
        appointment.put("illness", illness);
        appointment.put("role", "patient");
        appointment.put("source", "patient-appointment");
        appointment.put("status", "requested");
        appointment.put("createdAt", java.time.Instant.now().toString());

        synchronized (APPOINTMENTS) {
            APPOINTMENTS.add(appointment);
            try {
                saveManagementData();
            } catch (IOException e) {
                APPOINTMENTS.remove(appointment);
                return jsonError("Unable to save the appointment: " + e.getMessage());
            }
        }

        Map<String, String> response = new HashMap<>();
        response.put("success", "true");
        response.put("message", "Appointment request received for " + doctorName + " with a consultation fee of INR "
                + doctorFee + ". Payment preference: " + paymentPreference + ".");
        response.put("appointmentId", String.valueOf(appointment.get("id")));
        return response;
    }

    private static Map<String, String> manageSystem(Map<String, String> body) {
        String sessionToken = trimmedValue(body.get("sessionToken"));
        if (!isAdminSession(sessionToken)) {
            return jsonError("Administrator sign-in is required to view or change management records.");
        }

        String action = trimmedValue(body.get("action"));
        if ("dashboard".equals(action)) {
            return getManagementDashboard(trimmedValue(body.get("date")));
        }
        if ("appointment-status".equals(action)) {
            return updateAppointmentStatus(body);
        }
        if ("resend-appointment-approval".equals(action)) {
            return resendAppointmentApproval(body);
        }
        if ("record-payment".equals(action)) {
            return recordPayment(body);
        }
        return jsonError("Unknown management action.");
    }

    private static Map<String, String> manageBilling(Map<String, String> body) {
        String sessionToken = trimmedValue(body.get("sessionToken"));
        SessionInfo session = SESSIONS.get(sessionToken);
        if (session == null || (!"admin".equals(session.role) && !"staff".equals(session.role))) {
            return jsonError("Staff or administrator sign-in is required to manage bills.");
        }

        String action = trimmedValue(body.get("action"));
        if ("list".equals(action)) {
            return listBills();
        }
        if ("create".equals(action)) {
            return createBill(body, session);
        }
        if ("record-payment".equals(action)) {
            return recordBillPayment(body);
        }
        return jsonError("Unknown billing action.");
    }

    private static Map<String, String> createBill(Map<String, String> body, SessionInfo session) {
        String patientName = trimmedValue(body.get("patientName"));
        String patientReference = trimmedValue(body.get("patientReference"));
        String billType = trimmedValue(body.get("billType")).toLowerCase();
        String billDate = trimmedValue(body.get("date"));
        if (patientName.isEmpty() || patientName.length() > 120 || patientReference.length() > 64) {
            return jsonError("Enter a patient name and a valid patient ID or contact.");
        }
        if (!List.of("service", "pharmacy").contains(billType)) {
            return jsonError("Select a valid bill type.");
        }
        if (!isValidDate(billDate)) {
            return jsonError("Please select a valid bill date.");
        }

        int itemCount;
        try {
            itemCount = Integer.parseInt(trimmedValue(body.get("itemCount")));
        } catch (NumberFormatException e) {
            return jsonError("Add at least one valid bill item.");
        }
        if (itemCount < 1 || itemCount > 50 || ("service".equals(billType) && itemCount != 1)) {
            return jsonError("Add one service item or between 1 and 50 pharmacy items.");
        }

        List<Map<String, Object>> items = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (int index = 0; index < itemCount; index++) {
            String name = trimmedValue(body.get("item" + index + "Name"));
            if (name.isEmpty() || name.length() > 120) {
                return jsonError("Every bill item needs a name of at most 120 characters.");
            }
            BigDecimal quantity;
            BigDecimal unitPrice;
            try {
                quantity = new BigDecimal(trimmedValue(body.get("item" + index + "Quantity")))
                        .setScale(3, RoundingMode.UNNECESSARY);
                unitPrice = new BigDecimal(trimmedValue(body.get("item" + index + "UnitPrice")))
                        .setScale(2, RoundingMode.UNNECESSARY);
            } catch (NumberFormatException | ArithmeticException e) {
                return jsonError("Enter a valid quantity and unit price for every item.");
            }
            if (quantity.signum() <= 0 || unitPrice.signum() <= 0) {
                return jsonError("Item quantities and unit prices must be greater than zero.");
            }
            BigDecimal lineTotal = quantity.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP);
            total = total.add(lineTotal);
            Map<String, Object> item = new HashMap<>();
            item.put("name", name);
            item.put("quantity", quantity.stripTrailingZeros().toPlainString());
            item.put("unitPrice", unitPrice.toPlainString());
            item.put("lineTotal", lineTotal.toPlainString());
            items.add(item);
        }

        BigDecimal amountReceived;
        try {
            amountReceived = new BigDecimal(trimmedValue(body.get("amountReceived")))
                    .setScale(2, RoundingMode.UNNECESSARY);
        } catch (NumberFormatException | ArithmeticException e) {
            return jsonError("Enter the received amount with up to two decimal places.");
        }
        if (amountReceived.signum() < 0 || amountReceived.compareTo(total) > 0) {
            return jsonError("The received amount must be between zero and the bill total.");
        }
        String method = trimmedValue(body.get("method")).toLowerCase();
        if (amountReceived.signum() > 0 && !List.of("cash", "upi", "card", "bank transfer").contains(method)) {
            return jsonError("Select a valid payment method for the amount received.");
        }

        String billId = UUID.randomUUID().toString();
        try (Connection connection = getConnection()) {
            connection.setAutoCommit(false);
            try (PreparedStatement billStatement = connection.prepareStatement(
                    "INSERT INTO billing_records (id, patient_name, patient_reference, bill_type, bill_date, total_amount, created_by) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?)");
                 PreparedStatement itemStatement = connection.prepareStatement(
                         "INSERT INTO billing_items (bill_id, item_name, quantity, unit_price, line_total) VALUES (?, ?, ?, ?, ?)");
                 PreparedStatement paymentStatement = connection.prepareStatement(
                         "INSERT INTO billing_payments (bill_id, amount, paid_date, method) VALUES (?, ?, ?, ?)")) {
                billStatement.setString(1, billId);
                billStatement.setString(2, patientName);
                billStatement.setString(3, patientReference);
                billStatement.setString(4, billType);
                billStatement.setString(5, billDate);
                billStatement.setBigDecimal(6, total);
                billStatement.setString(7, session.userId);
                billStatement.executeUpdate();

                for (Map<String, Object> item : items) {
                    itemStatement.setString(1, billId);
                    itemStatement.setString(2, String.valueOf(item.get("name")));
                    itemStatement.setBigDecimal(3, new BigDecimal(String.valueOf(item.get("quantity"))));
                    itemStatement.setBigDecimal(4, new BigDecimal(String.valueOf(item.get("unitPrice"))));
                    itemStatement.setBigDecimal(5, new BigDecimal(String.valueOf(item.get("lineTotal"))));
                    itemStatement.addBatch();
                }
                itemStatement.executeBatch();
                if (amountReceived.signum() > 0) {
                    paymentStatement.setString(1, billId);
                    paymentStatement.setBigDecimal(2, amountReceived);
                    paymentStatement.setString(3, billDate);
                    paymentStatement.setString(4, method);
                    paymentStatement.executeUpdate();
                }
                connection.commit();
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            }
        } catch (SQLException e) {
            return jsonError("Unable to save the bill: " + e.getMessage());
        }

        Map<String, String> response = managementSuccess("Bill saved successfully.");
        response.put("billId", billId);
        response.put("total", total.toPlainString());
        return response;
    }

    private static Map<String, String> listBills() {
        List<Map<String, Object>> bills = new ArrayList<>();
        Map<String, List<Map<String, Object>>> itemsByBill = new HashMap<>();
        try (Connection connection = getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT b.id, b.patient_name, b.patient_reference, b.bill_type, b.bill_date, "
                             + "b.total_amount, b.created_by, COALESCE(SUM(p.amount), 0) AS amount_paid "
                             + "FROM billing_records b LEFT JOIN billing_payments p ON p.bill_id = b.id "
                             + "GROUP BY b.id, b.patient_name, b.patient_reference, b.bill_type, b.bill_date, "
                             + "b.total_amount, b.created_by ORDER BY b.created_at DESC LIMIT 100");
             ResultSet result = statement.executeQuery()) {
            while (result.next()) {
                Map<String, Object> bill = new HashMap<>();
                bill.put("id", result.getString("id"));
                bill.put("patientName", result.getString("patient_name"));
                bill.put("patientReference", result.getString("patient_reference"));
                bill.put("billType", result.getString("bill_type"));
                bill.put("date", result.getString("bill_date"));
                bill.put("total", result.getBigDecimal("total_amount").toPlainString());
                bill.put("amountPaid", result.getBigDecimal("amount_paid").setScale(2, RoundingMode.HALF_UP).toPlainString());
                bill.put("createdBy", result.getString("created_by"));
                bills.add(bill);
            }
        } catch (SQLException e) {
            return jsonError("Unable to load bills: " + e.getMessage());
        }

        try (Connection connection = getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT i.bill_id, i.item_name, i.quantity, i.unit_price, i.line_total "
                             + "FROM billing_items i JOIN billing_records b ON b.id = i.bill_id "
                             + "ORDER BY b.created_at DESC, i.id LIMIT 5000");
             ResultSet result = statement.executeQuery()) {
            while (result.next()) {
                Map<String, Object> item = new HashMap<>();
                item.put("name", result.getString("item_name"));
                item.put("quantity", result.getBigDecimal("quantity").stripTrailingZeros().toPlainString());
                item.put("unitPrice", result.getBigDecimal("unit_price").toPlainString());
                item.put("lineTotal", result.getBigDecimal("line_total").toPlainString());
                itemsByBill.computeIfAbsent(result.getString("bill_id"), ignored -> new ArrayList<>()).add(item);
            }
        } catch (SQLException e) {
            return jsonError("Unable to load bill items: " + e.getMessage());
        }

        for (Map<String, Object> bill : bills) {
            String billId = String.valueOf(bill.get("id"));
            BigDecimal total = new BigDecimal(String.valueOf(bill.get("total")));
            BigDecimal paid = new BigDecimal(String.valueOf(bill.get("amountPaid")));
            bill.put("due", total.subtract(paid).setScale(2, RoundingMode.HALF_UP).toPlainString());
            bill.put("items", toJsonArray(itemsByBill.getOrDefault(billId, List.of())));
        }
        Map<String, String> response = managementSuccess("Bills loaded.");
        response.put("data", toJsonArray(bills));
        return response;
    }

    private static Map<String, String> recordBillPayment(Map<String, String> body) {
        String billId = trimmedValue(body.get("billId"));
        String date = trimmedValue(body.get("date"));
        String method = trimmedValue(body.get("method")).toLowerCase();
        BigDecimal amount;
        try {
            amount = new BigDecimal(trimmedValue(body.get("amount")))
                    .setScale(2, RoundingMode.UNNECESSARY);
        } catch (NumberFormatException | ArithmeticException e) {
            return jsonError("Enter a valid payment amount with up to two decimal places.");
        }
        if (billId.isEmpty() || amount.signum() <= 0 || !isValidDate(date)
                || !List.of("cash", "upi", "card", "bank transfer").contains(method)) {
            return jsonError("Enter a valid bill payment amount, date, and method.");
        }

        try (Connection connection = getConnection()) {
            connection.setAutoCommit(false);
            try (PreparedStatement billStatement = connection.prepareStatement(
                    "SELECT total_amount FROM billing_records WHERE id = ? FOR UPDATE")) {
                billStatement.setString(1, billId);
                BigDecimal total;
                try (ResultSet result = billStatement.executeQuery()) {
                    if (!result.next()) {
                        connection.rollback();
                        return jsonError("The selected bill was not found.");
                    }
                    total = result.getBigDecimal("total_amount");
                }
                BigDecimal paid;
                try (PreparedStatement paidStatement = connection.prepareStatement(
                        "SELECT COALESCE(SUM(amount), 0) AS amount_paid FROM billing_payments WHERE bill_id = ?")) {
                    paidStatement.setString(1, billId);
                    try (ResultSet result = paidStatement.executeQuery()) {
                        result.next();
                        paid = result.getBigDecimal("amount_paid");
                    }
                }
                if (amount.compareTo(total.subtract(paid)) > 0) {
                    connection.rollback();
                    return jsonError("Payment exceeds the remaining bill balance.");
                }
                try (PreparedStatement paymentStatement = connection.prepareStatement(
                        "INSERT INTO billing_payments (bill_id, amount, paid_date, method) VALUES (?, ?, ?, ?)")) {
                    paymentStatement.setString(1, billId);
                    paymentStatement.setBigDecimal(2, amount);
                    paymentStatement.setString(3, date);
                    paymentStatement.setString(4, method);
                    paymentStatement.executeUpdate();
                }
                connection.commit();
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            }
        } catch (SQLException e) {
            return jsonError("Unable to record the bill payment: " + e.getMessage());
        }
        return managementSuccess("Payment recorded successfully.");
    }

    private static boolean isAdminSession(String sessionToken) {
        SessionInfo session = SESSIONS.get(sessionToken);
        return session != null && "admin".equals(session.role);
    }

    private static Map<String, String> listAdminAccounts(SessionInfo session) {
        List<Map<String, Object>> accounts = new ArrayList<>();
        for (UserAccount account : USERS.values()) {
            if (!"admin".equalsIgnoreCase(account.role)) {
                continue;
            }
            Map<String, Object> item = new HashMap<>();
            item.put("id", account.userId);
            item.put("name", account.name);
            item.put("email", account.email);
            item.put("current", String.valueOf(session.userId.equalsIgnoreCase(account.userId)));
            accounts.add(item);
        }
        accounts.sort(Comparator.comparing(item -> String.valueOf(item.get("email")), String.CASE_INSENSITIVE_ORDER));
        Map<String, String> response = new HashMap<>();
        response.put("success", "true");
        response.put("data", toJsonArray(accounts));
        return response;
    }

    private static Map<String, String> listPendingRegistrations() {
        List<Map<String, Object>> accounts = new ArrayList<>();
        for (UserAccount account : USERS.values()) {
            if (!"pending".equalsIgnoreCase(account.approvalStatus)
                    || (!"staff".equalsIgnoreCase(account.role) && !"doctor".equalsIgnoreCase(account.role))) {
                continue;
            }
            Map<String, Object> item = new HashMap<>();
            item.put("id", account.userId);
            item.put("name", account.name);
            item.put("email", account.email);
            item.put("role", account.role);
            accounts.add(item);
        }
        accounts.sort(Comparator.comparing(item -> String.valueOf(item.get("name")), String.CASE_INSENSITIVE_ORDER));
        Map<String, String> response = new HashMap<>();
        response.put("success", "true");
        response.put("data", toJsonArray(accounts));
        return response;
    }

    private static Map<String, String> listStaffDoctorAccounts() {
        List<Map<String, Object>> accounts = new ArrayList<>();
        for (UserAccount account : USERS.values()) {
            if (!"staff".equalsIgnoreCase(account.role) && !"doctor".equalsIgnoreCase(account.role)
                    || (!"approved".equalsIgnoreCase(account.approvalStatus)
                    && !"inactive".equalsIgnoreCase(account.approvalStatus))) {
                continue;
            }
            Map<String, Object> item = new HashMap<>();
            item.put("id", account.userId);
            item.put("name", account.name);
            item.put("email", account.email);
            item.put("role", account.role);
            item.put("status", account.approvalStatus);
            accounts.add(item);
        }
        accounts.sort(Comparator.comparing(item -> String.valueOf(item.get("name")), String.CASE_INSENSITIVE_ORDER));
        Map<String, String> response = new HashMap<>();
        response.put("success", "true");
        response.put("data", toJsonArray(accounts));
        return response;
    }

    private static Map<String, String> setStaffDoctorAccountStatus(Map<String, String> body, String status) {
        String accountId = trimmedValue(body.get("accountId"));
        String role = trimmedValue(body.get("role")).toLowerCase();
        if (accountId.isEmpty() || (!"staff".equals(role) && !"doctor".equals(role))) {
            return jsonError("Select a staff or doctor account.");
        }

        synchronized (USERS) {
            UserAccount account = USERS.get(userKey(role, accountId));
            if (account == null
                    || (!"approved".equalsIgnoreCase(account.approvalStatus)
                    && !"inactive".equalsIgnoreCase(account.approvalStatus))) {
                return jsonError("The selected staff or doctor account cannot be updated.");
            }
            try {
                updateApprovalStatus(role, accountId, status);
            } catch (SQLException e) {
                return jsonError("Unable to update the account status: " + e.getMessage());
            }
            account.approvalStatus = status;
            if ("inactive".equals(status)) {
                SESSIONS.entrySet().removeIf(entry ->
                        entry.getValue().role.equals(role)
                                && entry.getValue().userId.equalsIgnoreCase(accountId));
            }
        }
        return "approved".equals(status)
                ? managementSuccess("Account reactivated. The user can log in again.")
                : managementSuccess("Account deactivated. Active sessions have been revoked.");
    }

    private static Map<String, String> reviewRegistration(Map<String, String> body, String status) {
        String accountId = trimmedValue(body.get("accountId"));
        String role = trimmedValue(body.get("role")).toLowerCase();
        if (accountId.isEmpty() || (!"staff".equals(role) && !"doctor".equals(role))) {
            return jsonError("Select a pending staff or doctor registration to review.");
        }

        synchronized (USERS) {
            UserAccount account = USERS.get(userKey(role, accountId));
            if (account == null || !"pending".equalsIgnoreCase(account.approvalStatus)) {
                return jsonError("The selected registration is no longer pending.");
            }
            try {
                if ("rejected".equals(status)) {
                    deleteUser(role, accountId);
                } else {
                    updateApprovalStatus(role, accountId, status);
                }
            } catch (SQLException e) {
                return jsonError("Unable to update the registration: " + e.getMessage());
            }
            if ("rejected".equals(status)) {
                USERS.remove(userKey(role, accountId));
                SESSIONS.entrySet().removeIf(entry ->
                        entry.getValue().role.equals(role)
                                && entry.getValue().userId.equalsIgnoreCase(accountId));
            } else {
                account.approvalStatus = status;
            }
        }
        return "approved".equals(status)
                ? managementSuccess("Registration approved. The user can now log in.")
                : managementSuccess("Registration rejected and account data removed. The user may submit a new registration.");
    }

    private static Map<String, String> createAdminAccount(Map<String, String> body) {
        String name = trimmedValue(body.get("name"));
        String email = trimmedValue(body.get("email"));
        String password = trimmedValue(body.get("password"));
        if (name.isEmpty() || email.isEmpty() || password.isEmpty()) {
            return jsonError("Name, email, and password are required to create an administrator account.");
        }
        if (password.length() < 6) {
            return jsonError("Password must be at least 6 characters.");
        }
        synchronized (USERS) {
            if (findAdminByEmail(email) != null) {
                return jsonError("An administrator account with this email already exists.");
            }
            String userId = UUID.randomUUID().toString();
            UserAccount account;
            try {
                account = new UserAccount(userId, name, email, "", hashPassword(password), "admin");
                insertUser(account);
            } catch (SQLException e) {
                return jsonError("Unable to save the administrator account: " + e.getMessage());
            }
            addUser(account);
        }
        return managementSuccess("Administrator account created.");
    }

    private static Map<String, String> updateAdminAccount(Map<String, String> body) {
        String accountId = trimmedValue(body.get("accountId"));
        String name = trimmedValue(body.get("name"));
        String email = trimmedValue(body.get("email"));
        String password = trimmedValue(body.get("password"));
        if (accountId.isEmpty() || name.isEmpty() || email.isEmpty()) {
            return jsonError("Administrator name and email are required.");
        }
        if (!password.isEmpty() && password.length() < 6) {
            return jsonError("Password must be at least 6 characters.");
        }

        synchronized (USERS) {
            UserAccount account = USERS.get("admin:" + accountId.toLowerCase());
            if (account == null) {
                return jsonError("The selected administrator was not found.");
            }
            UserAccount duplicate = findAdminByEmail(email);
            if (duplicate != null && duplicate != account) {
                return jsonError("An administrator account with this email already exists.");
            }
            UserAccount updated;
            try {
                updated = new UserAccount(account.userId, name, email, account.phone,
                        password.isEmpty() ? account.password : hashPassword(password), account.role);
                updateUser(updated);
            } catch (SQLException e) {
                return jsonError("Unable to save the administrator account: " + e.getMessage());
            }
            USERS.put(userKey(account.role, account.userId), updated);
        }
        return managementSuccess("Administrator account updated.");
    }

    private static Map<String, String> deleteAdminAccount(Map<String, String> body, SessionInfo session) {
        String accountId = trimmedValue(body.get("accountId"));
        if (accountId.isEmpty()) {
            return jsonError("Select an administrator account to delete.");
        }
        if (session.userId.equalsIgnoreCase(accountId)) {
            return jsonError("You cannot delete the administrator account you are currently using.");
        }

        synchronized (USERS) {
            UserAccount account = USERS.get("admin:" + accountId.toLowerCase());
            if (account == null) {
                return jsonError("The selected administrator was not found.");
            }
            long adminCount = USERS.values().stream().filter(user -> "admin".equalsIgnoreCase(user.role)).count();
            if (adminCount <= 1) {
                return jsonError("At least one administrator account must remain.");
            }
            try {
                deleteUser(account.role, account.userId);
            } catch (SQLException e) {
                return jsonError("Unable to delete the administrator account: " + e.getMessage());
            }
            USERS.remove(userKey(account.role, account.userId));
            SESSIONS.entrySet().removeIf(entry -> accountId.equalsIgnoreCase(entry.getValue().userId));
        }
        return managementSuccess("Administrator account deleted.");
    }

    private static UserAccount findAdminByEmail(String email) {
        for (UserAccount account : USERS.values()) {
            if ("admin".equalsIgnoreCase(account.role) && account.email.equalsIgnoreCase(email)) {
                return account;
            }
        }
        return null;
    }

    private static Map<String, String> managementSuccess(String message) {
        Map<String, String> response = new HashMap<>();
        response.put("success", "true");
        response.put("message", message);
        return response;
    }

    private static Map<String, String> getManagementDashboard(String date) {
        if (!isValidDate(date)) {
            return jsonError("Please select a valid dashboard date.");
        }

        LocalDate selectedDate = LocalDate.parse(date);
        LocalDate trendStartDate = selectedDate.minusDays(6);
        int appointmentCount = 0;
        int completedVisits = 0;
        Map<String, Integer> statusCounts = new HashMap<>();
        List<Map<String, Object>> appointments = new ArrayList<>();
        Map<String, BigDecimal> revenueByDate = new HashMap<>();
        BigDecimal dailyRevenue = BigDecimal.ZERO;

        for (Map<String, Object> payment : PAYMENTS) {
            String paidDate = String.valueOf(payment.getOrDefault("date", ""));
            BigDecimal amount = new BigDecimal(String.valueOf(payment.getOrDefault("amount", "0")));
            revenueByDate.merge(paidDate, amount, BigDecimal::add);
            if (date.equals(paidDate)) {
                dailyRevenue = dailyRevenue.add(amount);
            }
        }
        try (Connection connection = getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT paid_date, SUM(amount) AS revenue FROM billing_payments "
                             + "WHERE paid_date BETWEEN ? AND ? GROUP BY paid_date")) {
            statement.setString(1, trendStartDate.toString());
            statement.setString(2, selectedDate.toString());
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    String paidDate = result.getString("paid_date");
                    BigDecimal amount = result.getBigDecimal("revenue");
                    revenueByDate.merge(paidDate, amount, BigDecimal::add);
                    if (date.equals(paidDate)) {
                        dailyRevenue = dailyRevenue.add(amount);
                    }
                }
            }
        } catch (SQLException e) {
            return jsonError("Unable to load billing revenue: " + e.getMessage());
        }

        List<Map<String, Object>> orderedAppointments = new ArrayList<>(APPOINTMENTS);
        orderedAppointments.sort(Comparator.comparing(item -> String.valueOf(item.getOrDefault("date", ""))
                + String.valueOf(item.getOrDefault("time", ""))));
        for (Map<String, Object> appointment : orderedAppointments) {
            String appointmentDate = String.valueOf(appointment.getOrDefault("date", ""));
            String status = String.valueOf(appointment.getOrDefault("status", "requested"));
            if (!date.equals(appointmentDate)) {
                continue;
            }
            appointmentCount++;
            statusCounts.merge(status, 1, Integer::sum);
            if ("completed".equals(status)) {
                completedVisits++;
            }

            Map<String, Object> item = new HashMap<>(appointment);
            BigDecimal paidTotal = BigDecimal.ZERO;
            for (Map<String, Object> payment : PAYMENTS) {
                if (String.valueOf(appointment.get("id")).equals(String.valueOf(payment.get("appointmentId")))) {
                    paidTotal = paidTotal.add(new BigDecimal(String.valueOf(payment.get("amount"))));
                }
            }
            item.put("paidTotal", paidTotal.setScale(2, RoundingMode.HALF_UP).toPlainString());
            appointments.add(item);
        }

        List<Map<String, Object>> statuses = new ArrayList<>();
        for (String status : new String[]{"requested", "confirmed", "completed", "cancelled"}) {
            Map<String, Object> item = new HashMap<>();
            item.put("status", status);
            item.put("count", String.valueOf(statusCounts.getOrDefault(status, 0)));
            statuses.add(item);
        }

        List<Map<String, Object>> trend = new ArrayList<>();
        for (int offset = 6; offset >= 0; offset--) {
            LocalDate trendDate = selectedDate.minusDays(offset);
            int visits = 0;
            for (Map<String, Object> appointment : APPOINTMENTS) {
                if (trendDate.toString().equals(appointment.get("date"))
                        && "completed".equals(appointment.getOrDefault("status", "requested"))) {
                    visits++;
                }
            }
            Map<String, Object> item = new HashMap<>();
            item.put("date", trendDate.toString());
            item.put("patients", String.valueOf(visits));
            item.put("revenue", revenueByDate.getOrDefault(trendDate.toString(), BigDecimal.ZERO)
                    .setScale(2, RoundingMode.HALF_UP).toPlainString());
            trend.add(item);
        }

        Map<String, String> response = new HashMap<>();
        response.put("success", "true");
        response.put("date", date);
        response.put("appointmentCount", String.valueOf(appointmentCount));
        response.put("patientVisits", String.valueOf(completedVisits));
        response.put("dailyRevenue", dailyRevenue.setScale(2, RoundingMode.HALF_UP).toPlainString());
        response.put("appointments", toJsonArray(appointments));
        response.put("statuses", toJsonArray(statuses));
        response.put("trend", toJsonArray(trend));
        return response;
    }

    private static Map<String, String> updateAppointmentStatus(Map<String, String> body) {
        String appointmentId = trimmedValue(body.get("appointmentId"));
        String status = trimmedValue(body.get("status")).toLowerCase();
        if (!List.of("requested", "confirmed", "completed", "cancelled").contains(status)) {
            return jsonError("Select a valid appointment status.");
        }

        synchronized (APPOINTMENTS) {
            Map<String, Object> appointment = findAppointment(appointmentId);
            if (appointment == null) {
                return jsonError("The selected appointment was not found.");
            }
            Object previousStatus = appointment.get("status");
            appointment.put("status", status);
            try {
                saveManagementData();
            } catch (IOException e) {
                appointment.put("status", previousStatus);
                return jsonError("Unable to save the appointment status: " + e.getMessage());
            }

            if ("confirmed".equals(status) && !"confirmed".equals(previousStatus)) {
                try {
                    sendAppointmentApprovalEmail(appointment);
                } catch (MessagingException | SQLException | IOException | com.google.zxing.WriterException e) {
                    appointment.put("status", previousStatus);
                    try {
                        saveManagementData();
                    } catch (IOException rollbackError) {
                        return jsonError("The approval email failed (" + e.getMessage()
                                + "), and the appointment status could not be reverted (" + rollbackError.getMessage() + ").");
                    }
                    return jsonError("Appointment was not approved because its email could not be sent: " + e.getMessage());
                }
            }
        }

        Map<String, String> response = new HashMap<>();
        response.put("success", "true");
        response.put("message", "confirmed".equals(status)
                ? "Appointment approved and payment instructions emailed to the patient."
                : "Appointment status updated.");
        return response;
    }

    private static Map<String, String> resendAppointmentApproval(Map<String, String> body) {
        String appointmentId = trimmedValue(body.get("appointmentId"));
        synchronized (APPOINTMENTS) {
            Map<String, Object> appointment = findAppointment(appointmentId);
            if (appointment == null) {
                return jsonError("The selected appointment was not found.");
            }
            if (!"confirmed".equals(appointment.get("status"))) {
                return jsonError("Approve the appointment before sending payment instructions.");
            }
            try {
                sendAppointmentApprovalEmail(appointment);
            } catch (MessagingException | SQLException | IOException | com.google.zxing.WriterException e) {
                return jsonError("Unable to send the approval email: " + e.getMessage());
            }
        }
        Map<String, String> response = new HashMap<>();
        response.put("success", "true");
        response.put("message", "Approval email sent to the patient.");
        return response;
    }

    private static void sendAppointmentApprovalEmail(Map<String, Object> appointment)
            throws MessagingException, SQLException, IOException, com.google.zxing.WriterException {
        String host = trimmedValue(System.getenv("HOSPITAL_SMTP_HOST"));
        String port = trimmedValue(System.getenv("HOSPITAL_SMTP_PORT"));
        String username = trimmedValue(System.getenv("HOSPITAL_SMTP_USER"));
        String password = System.getenv("HOSPITAL_SMTP_PASSWORD");
        String from = trimmedValue(System.getenv("HOSPITAL_SMTP_FROM"));
        if (host.isEmpty() || username.isEmpty() || password == null || password.isEmpty() || from.isEmpty()) {
            throw new MessagingException("SMTP is not configured. Set HOSPITAL_SMTP_HOST, HOSPITAL_SMTP_PORT, "
                    + "HOSPITAL_SMTP_USER, HOSPITAL_SMTP_PASSWORD, and HOSPITAL_SMTP_FROM, then retry.");
        }
        String recipient = trimmedValue(String.valueOf(appointment.getOrDefault("email", "")));
        try {
            new InternetAddress(recipient).validate();
        } catch (AddressException e) {
            throw new MessagingException("The appointment does not contain a valid patient email address.", e);
        }

        String accountName;
        String upiId;
        String bankName;
        String bankAccount;
        String ifsc;
        try (Connection connection = getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT receiving_account_name, receiving_upi_id, receiving_bank_name, receiving_bank_account, receiving_ifsc "
                             + "FROM site_settings WHERE id = 1");
             ResultSet result = statement.executeQuery()) {
            if (!result.next()) {
                throw new SQLException("Hospital payment details are not configured.");
            }
            accountName = trimmedValue(result.getString("receiving_account_name"));
            upiId = trimmedValue(result.getString("receiving_upi_id"));
            bankName = trimmedValue(result.getString("receiving_bank_name"));
            bankAccount = trimmedValue(result.getString("receiving_bank_account"));
            ifsc = trimmedValue(result.getString("receiving_ifsc"));
        }

        String name = String.valueOf(appointment.getOrDefault("name", "Patient"));
        String doctorName = String.valueOf(appointment.getOrDefault("doctorName", "Hospital doctor"));
        String date = String.valueOf(appointment.getOrDefault("date", ""));
        String time = String.valueOf(appointment.getOrDefault("time", ""));
        BigDecimal amount = new BigDecimal(String.valueOf(appointment.getOrDefault("doctorFee", "0.00")))
                .setScale(2, RoundingMode.HALF_UP);

        StringBuilder html = new StringBuilder("<h2>Appointment approved</h2><p>Dear ")
                .append(escapeHtml(name))
                .append(", your appointment request has been approved.</p><ul><li>Date: ")
                .append(escapeHtml(date)).append("</li><li>Time: ").append(escapeHtml(time))
                .append("</li><li>Doctor: ").append(escapeHtml(doctorName))
                .append("</li><li>Consultation fee: INR ").append(amount.toPlainString())
                .append("</li></ul><h3>Payment options</h3><ul>");
        byte[] qrImage = null;
        if (!upiId.isEmpty() && !accountName.isEmpty()) {
            html.append("<li>UPI: ").append(escapeHtml(upiId)).append(" (")
                    .append(escapeHtml(accountName)).append("). The UPI QR code is attached.</li>");
            qrImage = createQrPng(createUpiPaymentUri(upiId, accountName, amount));
        }
        if (!bankName.isEmpty() && !bankAccount.isEmpty() && !ifsc.isEmpty()) {
            html.append("<li>Bank transfer — beneficiary: ").append(escapeHtml(accountName))
                    .append("; bank: ").append(escapeHtml(bankName))
                    .append("; account number: ").append(escapeHtml(bankAccount))
                    .append("; IFSC: ").append(escapeHtml(ifsc)).append(".</li>");
        }
        html.append("<li>Cash or card at the hospital.</li></ul>")
                .append("<p>Please verify the beneficiary and amount before paying. This email is not a receipt; ")
                .append("the hospital will confirm payment separately after funds are received.</p>");

        String smtpPort = port.isEmpty() ? "587" : port;
        Properties properties = new Properties();
        properties.put("mail.smtp.host", host);
        properties.put("mail.smtp.port", smtpPort);
        properties.put("mail.smtp.auth", "true");
        properties.put("mail.smtp.starttls.enable", "true");
        properties.put("mail.smtp.starttls.required", "true");
        properties.put("mail.smtp.connectiontimeout", "10000");
        properties.put("mail.smtp.timeout", "10000");
        properties.put("mail.smtp.writetimeout", "10000");
        Session mailSession = Session.getInstance(properties, new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(username, password);
            }
        });
        MimeMessage email = new MimeMessage(mailSession);
        email.setFrom(new InternetAddress(from));
        email.setRecipients(Message.RecipientType.TO, InternetAddress.parse(recipient, false));
        email.setSubject("Your hospital appointment is approved", StandardCharsets.UTF_8.name());
        MimeMultipart content = new MimeMultipart("mixed");
        MimeBodyPart messagePart = new MimeBodyPart();
        messagePart.setContent(html.toString(), "text/html; charset=UTF-8");
        content.addBodyPart(messagePart);
        if (qrImage != null) {
            MimeBodyPart qrPart = new MimeBodyPart();
            qrPart.setDataHandler(new DataHandler(new ByteArrayDataSource(qrImage, "image/png")));
            qrPart.setFileName("hospital-upi-qr.png");
            content.addBodyPart(qrPart);
        }
        email.setContent(content);
        Transport.send(email);
    }

    private static String createUpiPaymentUri(String upiId, String accountName, BigDecimal amount) {
        return "upi://pay?pa=" + URLEncoder.encode(upiId, StandardCharsets.UTF_8)
                + "&am=" + amount.toPlainString()
                + "&cu=INR&tn=" + URLEncoder.encode("Hospital appointment", StandardCharsets.UTF_8)
                + "&pn=" + URLEncoder.encode(accountName, StandardCharsets.UTF_8);
    }

    private static byte[] createQrPng(String text) throws IOException, com.google.zxing.WriterException {
        Map<EncodeHintType, Object> hints = new HashMap<>();
        hints.put(EncodeHintType.MARGIN, 2);
        BitMatrix matrix = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 280, 280, hints);
        BufferedImage image = new BufferedImage(matrix.getWidth(), matrix.getHeight(), BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < matrix.getHeight(); y++) {
            for (int x = 0; x < matrix.getWidth(); x++) {
                image.setRGB(x, y, matrix.get(x, y) ? 0xFF000000 : 0xFFFFFFFF);
            }
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "PNG", output)) {
            throw new IOException("Unable to create the hospital UPI QR code.");
        }
        return output.toByteArray();
    }

    private static String escapeHtml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static Map<String, String> recordPayment(Map<String, String> body) {
        String appointmentId = trimmedValue(body.get("appointmentId"));
        String date = trimmedValue(body.get("date"));
        String method = trimmedValue(body.get("method")).toLowerCase();
        BigDecimal amount;
        try {
            amount = new BigDecimal(trimmedValue(body.get("amount"))).setScale(2, RoundingMode.UNNECESSARY);
        } catch (NumberFormatException | ArithmeticException e) {
            return jsonError("Enter a valid payment amount with up to two decimal places.");
        }
        if (amount.signum() <= 0) {
            return jsonError("Payment amount must be greater than zero.");
        }
        if (!isValidDate(date)) {
            return jsonError("Please select a valid payment date.");
        }
        if (!List.of("cash", "upi", "card", "bank transfer").contains(method)) {
            return jsonError("Select a valid payment method.");
        }

        Map<String, Object> payment = new HashMap<>();
        payment.put("id", UUID.randomUUID().toString());
        payment.put("appointmentId", appointmentId);
        payment.put("amount", amount.toPlainString());
        payment.put("date", date);
        payment.put("method", method);
        synchronized (APPOINTMENTS) {
            Map<String, Object> appointment = findAppointment(appointmentId);
            if (appointment == null) {
                return jsonError("The selected appointment was not found.");
            }
            BigDecimal fee = new BigDecimal(String.valueOf(appointment.getOrDefault("doctorFee", "0.00")));
            BigDecimal paidTotal = BigDecimal.ZERO;
            for (Map<String, Object> existingPayment : PAYMENTS) {
                if (appointmentId.equals(String.valueOf(existingPayment.get("appointmentId")))) {
                    paidTotal = paidTotal.add(new BigDecimal(String.valueOf(existingPayment.get("amount"))));
                }
            }
            BigDecimal remaining = fee.subtract(paidTotal).max(BigDecimal.ZERO);
            if (remaining.signum() == 0) {
                return jsonError("The appointment fee has already been paid in full.");
            }
            if (amount.compareTo(remaining) > 0) {
                return jsonError("Payment exceeds the remaining appointment fee of INR "
                        + remaining.setScale(2, RoundingMode.HALF_UP).toPlainString() + ".");
            }
            PAYMENTS.add(payment);
            try {
                saveManagementData();
            } catch (IOException e) {
                PAYMENTS.remove(payment);
                return jsonError("Unable to save the payment: " + e.getMessage());
            }
        }

        Map<String, String> response = new HashMap<>();
        response.put("success", "true");
        response.put("message", "Payment recorded.");
        response.put("paymentId", String.valueOf(payment.get("id")));
        return response;
    }

    private static Map<String, Object> findAppointment(String appointmentId) {
        for (Map<String, Object> appointment : APPOINTMENTS) {
            if (appointmentId.equals(String.valueOf(appointment.get("id")))) {
                return appointment;
            }
        }
        return null;
    }

    private static Properties loadLegacyProperties(Path file) throws IOException {
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(file)) {
            properties.load(input);
        }
        return properties;
    }

    private static void loadLegacyManagementData() throws IOException {
        Properties properties = loadLegacyProperties(MANAGEMENT_FILE);
        Map<String, Map<String, Object>> appointments = new HashMap<>();
        Map<String, Map<String, Object>> payments = new HashMap<>();
        for (String key : properties.stringPropertyNames()) {
            String[] parts = key.split("\\.", 3);
            if (parts.length != 3) {
                continue;
            }
            if ("appointment".equals(parts[0])) {
                appointments.computeIfAbsent(parts[1], ignored -> new HashMap<>())
                        .put(parts[2], properties.getProperty(key));
            } else if ("payment".equals(parts[0])) {
                payments.computeIfAbsent(parts[1], ignored -> new HashMap<>())
                        .put(parts[2], properties.getProperty(key));
            }
        }
        APPOINTMENTS.addAll(appointments.values());
        PAYMENTS.addAll(payments.values());
    }

    private static void loadLegacyDoctors() throws IOException {
        Properties properties = loadLegacyProperties(DOCTORS_FILE);
        for (String id : properties.stringPropertyNames()) {
            if (!id.startsWith("doctor.")) {
                continue;
            }
            String doctorId = id.substring("doctor.".length());
            if (BUILT_IN_DOCTOR_IDS.contains(doctorId)) {
                continue;
            }
            String name = properties.getProperty(id, "").trim();
            String specialty = properties.getProperty("specialty." + doctorId, "").trim();
            if (!name.isEmpty() && !specialty.isEmpty()) {
                DOCTORS.put(doctorId, new DoctorRecord(doctorId, name, specialty));
            }
        }
        for (String key : properties.stringPropertyNames()) {
            if (!key.startsWith("availability.")) {
                continue;
            }
            String value = key.substring("availability.".length());
            int dateSeparator = value.indexOf('.');
            if (dateSeparator < 1) {
                continue;
            }
            String doctorId = value.substring(0, dateSeparator);
            String date = value.substring(dateSeparator + 1);
            DoctorRecord doctor = DOCTORS.get(doctorId);
            if (doctor != null && isValidDate(date)) {
                doctor.availability.put(date, Boolean.parseBoolean(properties.getProperty(key)));
            }
        }
    }

    private static synchronized void loadManagementData() throws IOException {
        try (Connection connection = getConnection()) {
            if (tableIsEmpty(connection, "appointments") && Files.exists(MANAGEMENT_FILE)) {
                loadLegacyManagementData();
                saveManagementData();
                return;
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT id, name, email, mobile, appointment_date, appointment_time, message, doctor_id, doctor_name, doctor_fee, illness, role, source, status, created_at, payment_preference FROM appointments");
                 ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    Map<String, Object> appointment = new HashMap<>();
                    appointment.put("id", result.getString("id"));
                    appointment.put("name", result.getString("name"));
                    appointment.put("email", result.getString("email"));
                    appointment.put("mobile", result.getString("mobile"));
                    appointment.put("date", result.getString("appointment_date"));
                    appointment.put("time", result.getString("appointment_time"));
                    appointment.put("message", result.getString("message"));
                    appointment.put("doctorId", result.getString("doctor_id"));
                    appointment.put("doctorName", result.getString("doctor_name"));
                    appointment.put("doctorFee", result.getBigDecimal("doctor_fee") == null ? "0.00" : result.getBigDecimal("doctor_fee").toPlainString());
                    appointment.put("illness", result.getString("illness"));
                    appointment.put("role", result.getString("role"));
                    appointment.put("source", result.getString("source"));
                    appointment.put("status", result.getString("status"));
                    appointment.put("createdAt", result.getString("created_at"));
                    appointment.put("paymentPreference", result.getString("payment_preference"));
                    APPOINTMENTS.add(appointment);
                }
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT id, appointment_id, amount, paid_date, method FROM payments");
                 ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    Map<String, Object> payment = new HashMap<>();
                    payment.put("id", result.getString("id"));
                    payment.put("appointmentId", result.getString("appointment_id"));
                    payment.put("amount", result.getBigDecimal("amount").toPlainString());
                    payment.put("date", result.getString("paid_date"));
                    payment.put("method", result.getString("method"));
                    PAYMENTS.add(payment);
                }
            }
        } catch (SQLException e) {
            throw databaseIoFailure("Unable to load appointment and payment records", e);
        }
    }

    private static synchronized void saveManagementData() throws IOException {
        try (Connection connection = getConnection()) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("DELETE FROM payments");
                statement.executeUpdate("DELETE FROM appointments");
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO appointments (id, name, email, mobile, appointment_date, appointment_time, message, doctor_id, doctor_name, doctor_fee, illness, role, source, status, created_at, payment_preference) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                for (Map<String, Object> appointment : APPOINTMENTS) {
                    statement.setString(1, String.valueOf(appointment.get("id")));
                    statement.setString(2, String.valueOf(appointment.getOrDefault("name", "")));
                    statement.setString(3, String.valueOf(appointment.getOrDefault("email", "")));
                    statement.setString(4, String.valueOf(appointment.getOrDefault("mobile", "")));
                    statement.setString(5, String.valueOf(appointment.getOrDefault("date", "")));
                    statement.setString(6, String.valueOf(appointment.getOrDefault("time", "")));
                    statement.setString(7, String.valueOf(appointment.getOrDefault("message", "")));
                    statement.setString(8, String.valueOf(appointment.getOrDefault("doctorId", "")));
                    statement.setString(9, String.valueOf(appointment.getOrDefault("doctorName", "")));
                    statement.setBigDecimal(10, new BigDecimal(String.valueOf(appointment.getOrDefault("doctorFee", "0.00"))));
                    statement.setString(11, String.valueOf(appointment.getOrDefault("illness", "")));
                    statement.setString(12, String.valueOf(appointment.getOrDefault("role", "")));
                    statement.setString(13, String.valueOf(appointment.getOrDefault("source", "")));
                    statement.setString(14, String.valueOf(appointment.getOrDefault("status", "requested")));
                    statement.setString(15, String.valueOf(appointment.getOrDefault("createdAt", "")));
                    statement.setString(16, String.valueOf(appointment.getOrDefault("paymentPreference", "pay later")));
                    statement.addBatch();
                }
                statement.executeBatch();
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO payments (id, appointment_id, amount, paid_date, method) VALUES (?, ?, ?, ?, ?)")) {
                for (Map<String, Object> payment : PAYMENTS) {
                    statement.setString(1, String.valueOf(payment.get("id")));
                    statement.setString(2, String.valueOf(payment.get("appointmentId")));
                    statement.setBigDecimal(3, new BigDecimal(String.valueOf(payment.get("amount"))));
                    statement.setString(4, String.valueOf(payment.get("date")));
                    statement.setString(5, String.valueOf(payment.get("method")));
                    statement.addBatch();
                }
                statement.executeBatch();
            }
            connection.commit();
        } catch (SQLException e) {
            throw databaseIoFailure("Unable to save appointment and payment records", e);
        }
    }

    private static synchronized void loadDoctors() throws IOException {
        try (Connection connection = getConnection()) {
            if (tableIsEmpty(connection, "doctors") && Files.exists(DOCTORS_FILE)) {
                loadLegacyDoctors();
                if (!DOCTORS.isEmpty()) {
                    saveDoctors();
                    return;
                }
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT id, name, specialty, consultation_fee, photo_url FROM doctors");
                 ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    String doctorId = result.getString("id");
                    if (BUILT_IN_DOCTOR_IDS.contains(doctorId)) {
                        continue;
                    }
                    DOCTORS.put(doctorId, new DoctorRecord(
                            doctorId, result.getString("name"), result.getString("specialty"),
                            result.getBigDecimal("consultation_fee"), result.getString("photo_url")));
                }
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT doctor_id, availability_date, is_available FROM doctor_availability");
                 ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    DoctorRecord doctor = DOCTORS.get(result.getString("doctor_id"));
                    if (doctor != null) {
                        doctor.availability.put(result.getString("availability_date"),
                                result.getBoolean("is_available"));
                    }
                }
            }
            if (hasBuiltInDoctors(connection)) {
                removeBuiltInDoctors();
                saveDoctors();
            }
        } catch (SQLException e) {
            throw databaseIoFailure("Unable to load the doctor directory", e);
        }
    }

    private static boolean hasBuiltInDoctors(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT id FROM doctors");
             ResultSet result = statement.executeQuery()) {
            while (result.next()) {
                if (BUILT_IN_DOCTOR_IDS.contains(result.getString("id"))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void removeBuiltInDoctors() {
        DOCTORS.keySet().removeIf(BUILT_IN_DOCTOR_IDS::contains);
    }

    private static synchronized void saveDoctors() throws IOException {
        try (Connection connection = getConnection()) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("DELETE FROM doctor_availability");
                statement.executeUpdate("DELETE FROM doctors");
            }
            try (PreparedStatement doctorStatement = connection.prepareStatement(
                    "INSERT INTO doctors (id, name, specialty, consultation_fee, photo_url) VALUES (?, ?, ?, ?, ?)");
                 PreparedStatement availabilityStatement = connection.prepareStatement(
                         "INSERT INTO doctor_availability (doctor_id, availability_date, is_available) VALUES (?, ?, ?)")) {
                for (DoctorRecord doctor : DOCTORS.values()) {
                    doctorStatement.setString(1, doctor.id);
                    doctorStatement.setString(2, doctor.name);
                    doctorStatement.setString(3, doctor.specialty);
                    doctorStatement.setBigDecimal(4, doctor.consultationFee);
                    doctorStatement.setString(5, doctor.photoUrl);
                    doctorStatement.addBatch();
                    for (Map.Entry<String, Boolean> entry : doctor.availability.entrySet()) {
                        availabilityStatement.setString(1, doctor.id);
                        availabilityStatement.setString(2, entry.getKey());
                        availabilityStatement.setBoolean(3, entry.getValue());
                        availabilityStatement.addBatch();
                    }
                }
                doctorStatement.executeBatch();
                availabilityStatement.executeBatch();
            }
            connection.commit();
        } catch (SQLException e) {
            throw databaseIoFailure("Unable to save the doctor directory", e);
        }
    }

    private static void initializeDatabase() throws SQLException {
        try (Connection connection = getConnection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS users ("
                    + "user_id VARCHAR(64) NOT NULL, role VARCHAR(20) NOT NULL, name VARCHAR(100) NOT NULL, "
                    + "email VARCHAR(254) NOT NULL, phone VARCHAR(32) NOT NULL DEFAULT '', "
                    + "password_hash VARCHAR(512) NOT NULL, PRIMARY KEY (role, user_id), "
                    + "UNIQUE KEY uq_users_role_email (role, email)) ENGINE=InnoDB");
            ensureColumnExists(connection, statement, "users", "approval_status",
                    "VARCHAR(20) NOT NULL DEFAULT 'approved'");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS account_approval_migrations ("
                    + "version VARCHAR(100) NOT NULL PRIMARY KEY) ENGINE=InnoDB");
            migrateExistingStaffAndDoctorApprovals(connection);
            removeExistingNonAdminAccounts(connection);
            removePreviouslyRejectedRegistrations(connection);
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS doctors ("
                    + "id VARCHAR(64) NOT NULL PRIMARY KEY, name VARCHAR(120) NOT NULL, "
                    + "specialty VARCHAR(120) NOT NULL, consultation_fee DECIMAL(12,2) NOT NULL DEFAULT 0.00, "
                    + "photo_url VARCHAR(500) NOT NULL DEFAULT '') ENGINE=InnoDB");
            ensureColumnExists(connection, statement, "doctors", "consultation_fee",
                    "DECIMAL(12,2) NOT NULL DEFAULT 0.00");
            ensureColumnExists(connection, statement, "doctors", "photo_url",
                    "VARCHAR(500) NOT NULL DEFAULT ''");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS doctor_availability ("
                    + "doctor_id VARCHAR(64) NOT NULL, availability_date CHAR(10) NOT NULL, "
                    + "is_available BOOLEAN NOT NULL, PRIMARY KEY (doctor_id, availability_date), "
                    + "CONSTRAINT fk_availability_doctor FOREIGN KEY (doctor_id) REFERENCES doctors(id) "
                    + "ON DELETE CASCADE) ENGINE=InnoDB");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS appointments ("
                    + "id VARCHAR(64) NOT NULL PRIMARY KEY, name VARCHAR(120) NOT NULL, "
                    + "email VARCHAR(254) NOT NULL, mobile VARCHAR(32) NOT NULL, "
                    + "appointment_date CHAR(10) NOT NULL, appointment_time VARCHAR(16) NOT NULL, "
                    + "message TEXT NOT NULL, doctor_id VARCHAR(64) NOT NULL DEFAULT '', doctor_name VARCHAR(120) NOT NULL DEFAULT '', "
                    + "doctor_fee DECIMAL(12,2) NOT NULL DEFAULT 0.00, illness VARCHAR(255) NOT NULL DEFAULT '', "
                    + "role VARCHAR(20) NOT NULL, source VARCHAR(64) NOT NULL, "
                    + "status VARCHAR(32) NOT NULL, created_at VARCHAR(40) NOT NULL, "
                    + "INDEX idx_appointments_date (appointment_date)) ENGINE=InnoDB");
            ensureColumnExists(connection, statement, "appointments", "doctor_id",
                    "VARCHAR(64) NOT NULL DEFAULT ''");
            ensureColumnExists(connection, statement, "appointments", "doctor_name",
                    "VARCHAR(120) NOT NULL DEFAULT ''");
            ensureColumnExists(connection, statement, "appointments", "doctor_fee",
                    "DECIMAL(12,2) NOT NULL DEFAULT 0.00");
            ensureColumnExists(connection, statement, "appointments", "illness",
                    "VARCHAR(255) NOT NULL DEFAULT ''");
            ensureColumnExists(connection, statement, "appointments", "payment_preference",
                    "VARCHAR(20) NOT NULL DEFAULT 'pay later'");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS payments ("
                    + "id VARCHAR(64) NOT NULL PRIMARY KEY, appointment_id VARCHAR(64) NOT NULL, "
                    + "amount DECIMAL(12,2) NOT NULL, paid_date CHAR(10) NOT NULL, method VARCHAR(32) NOT NULL, "
                    + "INDEX idx_payments_date (paid_date), "
                    + "CONSTRAINT fk_payment_appointment FOREIGN KEY (appointment_id) REFERENCES appointments(id) "
                    + "ON DELETE CASCADE) ENGINE=InnoDB");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS billing_records ("
                    + "id VARCHAR(64) NOT NULL PRIMARY KEY, patient_name VARCHAR(120) NOT NULL, "
                    + "patient_reference VARCHAR(64) NOT NULL DEFAULT '', bill_type VARCHAR(20) NOT NULL, "
                    + "bill_date CHAR(10) NOT NULL, total_amount DECIMAL(12,2) NOT NULL, "
                    + "created_by VARCHAR(64) NOT NULL, created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "INDEX idx_billing_date (bill_date), INDEX idx_billing_patient (patient_name)) ENGINE=InnoDB");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS billing_items ("
                    + "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, bill_id VARCHAR(64) NOT NULL, "
                    + "item_name VARCHAR(120) NOT NULL, quantity DECIMAL(10,3) NOT NULL, "
                    + "unit_price DECIMAL(12,2) NOT NULL, line_total DECIMAL(12,2) NOT NULL, "
                    + "INDEX idx_billing_items_bill (bill_id), "
                    + "CONSTRAINT fk_billing_item_bill FOREIGN KEY (bill_id) REFERENCES billing_records(id) "
                    + "ON DELETE CASCADE) ENGINE=InnoDB");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS billing_payments ("
                    + "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, bill_id VARCHAR(64) NOT NULL, "
                    + "amount DECIMAL(12,2) NOT NULL, paid_date CHAR(10) NOT NULL, method VARCHAR(32) NOT NULL, "
                    + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, INDEX idx_billing_payment_date (paid_date), "
                    + "CONSTRAINT fk_billing_payment_bill FOREIGN KEY (bill_id) REFERENCES billing_records(id) "
                    + "ON DELETE CASCADE) ENGINE=InnoDB");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS site_settings ("
                    + "id TINYINT NOT NULL PRIMARY KEY, hero_heading VARCHAR(160) NOT NULL, "
                    + "hero_description VARCHAR(500) NOT NULL, hero_image_url VARCHAR(500) NOT NULL, "
                    + "receiving_account_name VARCHAR(120) NOT NULL DEFAULT '', "
                    + "receiving_upi_id VARCHAR(120) NOT NULL DEFAULT '9569865344@ibl', "
                    + "receiving_bank_name VARCHAR(120) NOT NULL DEFAULT '', "
                    + "receiving_bank_account VARCHAR(34) NOT NULL DEFAULT '', "
                    + "receiving_ifsc VARCHAR(11) NOT NULL DEFAULT '', "
                    + "content_seeded BOOLEAN NOT NULL DEFAULT FALSE) ENGINE=InnoDB");
            ensureColumnExists(connection, statement, "site_settings", "receiving_account_name",
                    "VARCHAR(120) NOT NULL DEFAULT ''");
            ensureColumnExists(connection, statement, "site_settings", "receiving_upi_id",
                    "VARCHAR(120) NOT NULL DEFAULT '9569865344@ibl'");
            ensureColumnExists(connection, statement, "site_settings", "receiving_bank_name",
                    "VARCHAR(120) NOT NULL DEFAULT ''");
            ensureColumnExists(connection, statement, "site_settings", "receiving_bank_account",
                    "VARCHAR(34) NOT NULL DEFAULT ''");
            ensureColumnExists(connection, statement, "site_settings", "receiving_ifsc",
                    "VARCHAR(11) NOT NULL DEFAULT ''");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS site_specialties ("
                    + "id VARCHAR(64) NOT NULL PRIMARY KEY, title VARCHAR(100) NOT NULL, "
                    + "description VARCHAR(1000) NOT NULL, doctor VARCHAR(120) NOT NULL DEFAULT '', "
                    + "qualification VARCHAR(255) NOT NULL DEFAULT '', image_url VARCHAR(500) NOT NULL, "
                    + "image_alt VARCHAR(255) NOT NULL DEFAULT '', icon VARCHAR(50) NOT NULL DEFAULT 'fa-stethoscope', "
                    + "sort_order INT NOT NULL DEFAULT 0) ENGINE=InnoDB");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS site_news ("
                    + "id VARCHAR(64) NOT NULL PRIMARY KEY, title VARCHAR(160) NOT NULL, "
                    + "image_url VARCHAR(500) NOT NULL, image_alt VARCHAR(255) NOT NULL DEFAULT '', "
                    + "sort_order INT NOT NULL DEFAULT 0) ENGINE=InnoDB");
            seedInitialSiteContent(connection);
        }
    }

    private static void migrateExistingStaffAndDoctorApprovals(Connection connection) throws SQLException {
        connection.setAutoCommit(false);
        try {
            int migrationStarted;
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT IGNORE INTO account_approval_migrations (version) VALUES (?)")) {
                statement.setString(1, "staff-doctor-approval-required-v1");
                migrationStarted = statement.executeUpdate();
            }
            if (migrationStarted == 1) {
                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE users SET approval_status = 'pending' "
                                + "WHERE role IN ('staff', 'doctor') AND approval_status <> 'pending'")) {
                    statement.executeUpdate();
                }
            }
            connection.commit();
        } catch (SQLException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(true);
        }
    }

    private static void removeExistingNonAdminAccounts(Connection connection) throws SQLException {
        connection.setAutoCommit(false);
        try {
            int migrationStarted;
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT IGNORE INTO account_approval_migrations (version) VALUES (?)")) {
                statement.setString(1, "remove-existing-non-admin-accounts-v1");
                migrationStarted = statement.executeUpdate();
            }
            if (migrationStarted == 1) {
                try (PreparedStatement statement = connection.prepareStatement(
                        "DELETE FROM users WHERE LOWER(role) <> 'admin'")) {
                    statement.executeUpdate();
                }
            }
            connection.commit();
        } catch (SQLException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(true);
        }
    }

    private static void seedInitialSiteContent(Connection connection) throws SQLException {
        try (PreparedStatement insertSettings = connection.prepareStatement(
                "INSERT IGNORE INTO site_settings (id, hero_heading, hero_description, hero_image_url, content_seeded) "
                        + "VALUES (1, ?, ?, ?, FALSE)")) {
            insertSettings.setString(1, "Your health,\nour priority.");
            insertSettings.setString(2,
                    "Expert doctors, thoughtful care, and modern facilities — here for you and your family at every step.");
            insertSettings.setString(3,
                    "https://images.unsplash.com/photo-1538108149393-fbbd81895907?auto=format&fit=crop&w=2000&q=85");
            insertSettings.executeUpdate();
        }

        boolean seeded;
        try (PreparedStatement selectSettings = connection.prepareStatement(
                "SELECT content_seeded FROM site_settings WHERE id = 1");
             ResultSet result = selectSettings.executeQuery()) {
            if (!result.next()) {
                throw new SQLException("Homepage settings could not be initialized.");
            }
            seeded = result.getBoolean("content_seeded");
        }
        if (seeded) {
            return;
        }

        String[][] specialties = {
                {"cardiology", "Cardiology", "Cardiology focuses on the evaluation and care of the heart and circulatory system.",
                        "Dr. John Smith · Cardiologist", "MBBS, MD (General Medicine), followed by DM/DNB Cardiology.",
                        "https://images.unsplash.com/photo-1612349317150-e413f6a5b16d?auto=format&fit=crop&w=900&q=80",
                        "Illustrative doctor portrait for cardiology", "fa-heart-pulse"},
                {"dentistry", "Dentistry", "Dentistry supports oral health through preventive care, assessment, and treatment of teeth and gums.",
                        "Dr. S. Raj · Dentist", "BDS; MDS", "assets/dentist-profile.jpeg",
                        "Provided profile photo for Dr. S. Raj, dentist", "fa-tooth"},
                {"neurology", "Neurology", "Neurology provides assessment and care for conditions affecting the brain, spinal cord, and nerves.",
                        "Dr. K. K. Dubey · Neurologist", "MBBS, MD. DM/DNB Neurology",
                        "https://images.unsplash.com/photo-1538108149393-fbbd81895907?auto=format&fit=crop&w=900&q=80",
                        "Illustrative hospital care image for neurology", "fa-brain"},
                {"ophthalmology", "Ophthalmology", "Ophthalmology focuses on eye health, vision assessments, and care for eye conditions.",
                        "Specialist profile not provided", "MBBS followed by MS/MD/DNB Ophthalmology.",
                        "https://images.unsplash.com/photo-1559839734-2b71ea197ec2?auto=format&fit=crop&w=900&q=80",
                        "Illustrative doctor portrait; ophthalmology provider not listed", "fa-eye"},
                {"orthopedics", "Orthopedics", "Orthopedics provides care for bones, joints, muscles, and other parts of the musculoskeletal system.",
                        "Specialist profile not provided", "MBBS followed by MS/DNB Orthopaedics.",
                        "https://images.unsplash.com/photo-1612349317150-e413f6a5b16d?auto=format&fit=crop&w=900&q=80",
                        "Illustrative doctor portrait; orthopedics provider not listed", "fa-bone"},
                {"medicine", "Medicine", "Medicine offers general assessment and care to help patients manage common health concerns.",
                        "Specialist profile not provided", "MBBS; MD/DNB General Medicine for specialist practice.",
                        "https://images.unsplash.com/photo-1594824476967-48c8b964273f?auto=format&fit=crop&w=900&q=80",
                        "Illustrative doctor portrait; medicine provider not listed", "fa-stethoscope"}
        };
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT IGNORE INTO site_specialties "
                        + "(id, title, description, doctor, qualification, image_url, image_alt, icon, sort_order) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            for (int i = 0; i < specialties.length; i++) {
                for (int field = 0; field < specialties[i].length; field++) {
                    insert.setString(field + 1, specialties[i][field]);
                }
                insert.setInt(9, i);
                insert.addBatch();
            }
            insert.executeBatch();
        }
        String[][] news = {
                {"medical-research", "Medical Research Update",
                        "https://images.unsplash.com/photo-1576091160550-2173dba999ef?auto=format&fit=crop&w=1200&q=80",
                        "Medical research update"},
                {"healthcare-innovation", "Healthcare Innovation",
                        "https://images.unsplash.com/photo-1584515933487-779824d29309?auto=format&fit=crop&w=1200&q=80",
                        "Healthcare innovation"}
        };
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT IGNORE INTO site_news (id, title, image_url, image_alt, sort_order) VALUES (?, ?, ?, ?, ?)")) {
            for (int i = 0; i < news.length; i++) {
                for (int field = 0; field < news[i].length; field++) {
                    insert.setString(field + 1, news[i][field]);
                }
                insert.setInt(5, i);
                insert.addBatch();
            }
            insert.executeBatch();
        }
        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE site_settings SET content_seeded = TRUE WHERE id = 1")) {
            update.executeUpdate();
        }
    }

    private static void ensureColumnExists(Connection connection, Statement statement, String table,
                                           String column, String definition) throws SQLException {
        try (ResultSet columns = connection.getMetaData().getColumns(connection.getCatalog(), null, table, column)) {
            if (!columns.next()) {
                statement.executeUpdate("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
            }
        }
    }

    private static Connection getConnection() throws SQLException {
        String url = System.getenv().getOrDefault("HOSPITAL_DB_URL", DEFAULT_DATABASE_URL);
        String user = System.getenv().getOrDefault("HOSPITAL_DB_USER", "root");
        String password = System.getenv().getOrDefault("HOSPITAL_DB_PASSWORD", "");
        return DriverManager.getConnection(url, user, password);
    }

    private static boolean tableIsEmpty(Connection connection, String table) throws SQLException {
        if (!List.of("appointments", "doctors").contains(table)) {
            throw new IllegalArgumentException("Unsupported table name.");
        }
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
            return result.next() && result.getLong(1) == 0;
        }
    }

    private static void insertUser(UserAccount account) throws SQLException {
        try (Connection connection = getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "INSERT INTO users (user_id, role, name, email, phone, password_hash, approval_status) "
                             + "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, account.userId);
            statement.setString(2, account.role.toLowerCase());
            statement.setString(3, account.name);
            statement.setString(4, account.email);
            statement.setString(5, account.phone);
            statement.setString(6, account.password);
            statement.setString(7, account.approvalStatus);
            statement.executeUpdate();
        }
    }

    private static void updateApprovalStatus(String role, String userId, String approvalStatus) throws SQLException {
        try (Connection connection = getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE users SET approval_status = ? WHERE role = ? AND user_id = ?")) {
            statement.setString(1, approvalStatus);
            statement.setString(2, role.toLowerCase());
            statement.setString(3, userId);
            if (statement.executeUpdate() == 0) {
                throw new SQLException("The registration no longer exists in the database.");
            }
        }
    }

    private static void updateUser(UserAccount account) throws SQLException {
        try (Connection connection = getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE users SET name = ?, email = ?, phone = ?, password_hash = ? "
                             + "WHERE role = ? AND user_id = ?")) {
            statement.setString(1, account.name);
            statement.setString(2, account.email);
            statement.setString(3, account.phone);
            statement.setString(4, account.password);
            statement.setString(5, account.role.toLowerCase());
            statement.setString(6, account.userId);
            if (statement.executeUpdate() == 0) {
                throw new SQLException("The account no longer exists in the database.");
            }
        }
    }

    private static void deleteUser(String role, String userId) throws SQLException {
        try (Connection connection = getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "DELETE FROM users WHERE role = ? AND user_id = ?")) {
            statement.setString(1, role.toLowerCase());
            statement.setString(2, userId);
            statement.executeUpdate();
        }
    }

    private static String userKey(String role, String userId) {
        return role.toLowerCase() + ":" + userId.toLowerCase();
    }

    private static String hashPassword(String password) {
        byte[] salt = new byte[16];
        SECURE_RANDOM.nextBytes(salt);
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 120_000, 256);
        try {
            byte[] hash = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            return "pbkdf2$120000$" + Base64.getEncoder().encodeToString(salt)
                    + "$" + Base64.getEncoder().encodeToString(hash);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Password hashing is unavailable.", e);
        } finally {
            spec.clearPassword();
        }
    }

    private static boolean verifyPassword(String password, String encoded) {
        String[] parts = encoded.split("\\$", 4);
        if (parts.length != 4 || !"pbkdf2".equals(parts[0])) {
            return false;
        }
        try {
            int iterations = Integer.parseInt(parts[1]);
            byte[] salt = Base64.getDecoder().decode(parts[2]);
            byte[] expected = Base64.getDecoder().decode(parts[3]);
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, expected.length * 8);
            try {
                byte[] actual = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                        .generateSecret(spec).getEncoded();
                return java.security.MessageDigest.isEqual(expected, actual);
            } finally {
                spec.clearPassword();
            }
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return false;
        }
    }

    private static IOException databaseIoFailure(String message, SQLException cause) {
        return new IOException(message + ": " + cause.getMessage(), cause);
    }

    private static IllegalStateException databaseFailure(String message, SQLException cause) {
        return new IllegalStateException(message + ": " + cause.getMessage(), cause);
    }

    private static Map<String, String> getDoctors(Map<String, String> body) {
        String date = trimmedValue(body.get("date"));
        if (!isValidDate(date)) {
            return jsonError("Please select a valid date.");
        }

        List<Map<String, Object>> doctors = new ArrayList<>();
        List<DoctorRecord> ordered = new ArrayList<>(DOCTORS.values());
        ordered.sort((first, second) -> first.name.compareToIgnoreCase(second.name));
        int availableCount = 0;
        for (DoctorRecord doctor : ordered) {
            boolean available = Boolean.TRUE.equals(doctor.availability.get(date));
            if (available) {
                availableCount++;
            }
            Map<String, Object> item = new HashMap<>();
            item.put("id", doctor.id);
            item.put("name", doctor.name);
            item.put("specialty", doctor.specialty);
            item.put("fee", doctor.consultationFee.toPlainString());
            item.put("photoUrl", doctor.photoUrl);
            item.put("available", String.valueOf(available));
            doctors.add(item);
        }

        Map<String, String> response = new HashMap<>();
        response.put("success", "true");
        response.put("date", date);
        response.put("availableCount", String.valueOf(availableCount));
        response.put("data", toJsonArray(doctors));
        return response;
    }

    private static Map<String, String> getSiteContent() {
        try (Connection connection = getConnection()) {
            Map<String, Object> hero = new HashMap<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT hero_heading, hero_description, hero_image_url FROM site_settings WHERE id = 1");
                 ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    return jsonError("Homepage content has not been initialized.");
                }
                hero.put("heading", result.getString("hero_heading"));
                hero.put("description", result.getString("hero_description"));
                hero.put("imageUrl", result.getString("hero_image_url"));
            }

            List<Map<String, Object>> specialties = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT id, title, description, doctor, qualification, image_url, image_alt, icon "
                            + "FROM site_specialties ORDER BY sort_order, title");
                 ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    Map<String, Object> item = new HashMap<>();
                    item.put("id", result.getString("id"));
                    item.put("title", result.getString("title"));
                    item.put("description", result.getString("description"));
                    item.put("doctor", result.getString("doctor"));
                    item.put("qualification", result.getString("qualification"));
                    item.put("imageUrl", result.getString("image_url"));
                    item.put("imageAlt", result.getString("image_alt"));
                    item.put("icon", result.getString("icon"));
                    specialties.add(item);
                }
            }

            List<Map<String, Object>> news = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT id, title, image_url, image_alt FROM site_news ORDER BY sort_order, title");
                 ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    Map<String, Object> item = new HashMap<>();
                    item.put("id", result.getString("id"));
                    item.put("title", result.getString("title"));
                    item.put("imageUrl", result.getString("image_url"));
                    item.put("imageAlt", result.getString("image_alt"));
                    news.add(item);
                }
            }

            String heroJson = toJsonArray(List.of(hero));
            String data = "{\"hero\":" + heroJson.substring(1, heroJson.length() - 1)
                    + ",\"specialties\":" + toJsonArray(specialties)
                    + ",\"news\":" + toJsonArray(news) + "}";
            Map<String, String> response = new HashMap<>();
            response.put("success", "true");
            response.put("data", data);
            return response;
        } catch (SQLException e) {
            return jsonError("Unable to load website content: " + e.getMessage());
        }
    }

    private static Map<String, String> getPaymentAccount(Map<String, String> body) {
        SessionInfo session = SESSIONS.get(trimmedValue(body.get("sessionToken")));
        if (session == null || !"admin".equals(session.role)) {
            return jsonError("Administrator sign-in is required to view payment receiving details.");
        }
        try (Connection connection = getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT receiving_account_name, receiving_upi_id, receiving_bank_name, "
                             + "receiving_bank_account, receiving_ifsc FROM site_settings WHERE id = 1");
             ResultSet result = statement.executeQuery()) {
            if (!result.next()) {
                return jsonError("Hospital payment details are not configured.");
            }
            Map<String, Object> account = new HashMap<>();
            account.put("accountName", result.getString("receiving_account_name"));
            account.put("upiId", result.getString("receiving_upi_id"));
            account.put("bankName", result.getString("receiving_bank_name"));
            account.put("bankAccount", result.getString("receiving_bank_account"));
            account.put("ifsc", result.getString("receiving_ifsc"));
            Map<String, String> response = new HashMap<>();
            response.put("success", "true");
            response.put("data", toJsonArray(List.of(account)));
            return response;
        } catch (SQLException e) {
            return jsonError("Unable to load payment receiving details: " + e.getMessage());
        }
    }

    private static Map<String, String> manageSiteContent(Map<String, String> body) {
        String sessionToken = trimmedValue(body.get("sessionToken"));
        SessionInfo session = SESSIONS.get(sessionToken);
        if (session == null || !"admin".equals(session.role)) {
            return jsonError("Administrator sign-in is required to manage website content.");
        }

        String action = trimmedValue(body.get("action"));
        String imageData = trimmedValue(body.get("imageData"));
        String savedImagePath = "";
        try (Connection connection = getConnection()) {
            if ("save-hero".equals(action)) {
                String heading = trimmedValue(body.get("heading"));
                String description = trimmedValue(body.get("description"));
                if (heading.isEmpty() || heading.length() > 160 || description.isEmpty() || description.length() > 500) {
                    return jsonError("Homepage headline and description are required and must be within their limits.");
                }
                String imageUrl = getHeroImage(connection);
                if (!imageData.isEmpty()) {
                    savedImagePath = storeSiteImage(imageData);
                    imageUrl = savedImagePath;
                }
                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE site_settings SET hero_heading = ?, hero_description = ?, hero_image_url = ? WHERE id = 1")) {
                    statement.setString(1, heading);
                    statement.setString(2, description);
                    statement.setString(3, imageUrl);
                    statement.executeUpdate();
                }
            } else if ("save-payment-account".equals(action)) {
                String accountName = trimmedValue(body.get("accountName"));
                String upiId = trimmedValue(body.get("upiId"));
                String bankName = trimmedValue(body.get("bankName"));
                String bankAccount = trimmedValue(body.get("bankAccount")).replaceAll("\\s", "");
                String ifsc = trimmedValue(body.get("ifsc")).toUpperCase();
                if (accountName.length() > 120 || upiId.length() > 120 || bankName.length() > 120
                        || bankAccount.length() > 34 || ifsc.length() > 11) {
                    return jsonError("Payment details exceed the allowed field lengths.");
                }
                if (!upiId.isEmpty() && !upiId.matches("[A-Za-z0-9._-]{2,100}@[A-Za-z0-9.-]{2,30}")) {
                    return jsonError("Enter a valid UPI ID.");
                }
                boolean hasAnyBankDetail = !bankName.isEmpty() || !bankAccount.isEmpty() || !ifsc.isEmpty();
                if (!upiId.isEmpty() && accountName.isEmpty()) {
                    return jsonError("Enter the beneficiary/account name for UPI payments.");
                }
                if (hasAnyBankDetail && accountName.isEmpty()) {
                    return jsonError("Enter the beneficiary/account name for bank transfers.");
                }
                if (hasAnyBankDetail && (accountName.isEmpty() || bankName.isEmpty()
                        || bankAccount.isEmpty() || !ifsc.matches("[A-Z]{4}0[A-Z0-9]{6}"))) {
                    return jsonError("Enter the beneficiary name, bank name, account number, and valid IFSC together.");
                }
                if (hasAnyBankDetail && !bankAccount.matches("[0-9]{6,34}")) {
                    return jsonError("Bank account number must contain 6 to 34 digits.");
                }
                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE site_settings SET receiving_account_name = ?, receiving_upi_id = ?, "
                                + "receiving_bank_name = ?, receiving_bank_account = ?, receiving_ifsc = ? WHERE id = 1")) {
                    statement.setString(1, accountName);
                    statement.setString(2, upiId);
                    statement.setString(3, bankName);
                    statement.setString(4, bankAccount);
                    statement.setString(5, ifsc);
                    if (statement.executeUpdate() == 0) {
                        return jsonError("Hospital website settings could not be found.");
                    }
                }
            } else if ("add-specialty".equals(action)) {
                String title = trimmedValue(body.get("title"));
                String description = trimmedValue(body.get("description"));
                if (title.isEmpty() || title.length() > 100 || description.length() > 1000) {
                    return jsonError("Speciality name is required and must be at most 100 characters; description must be at most 1000 characters.");
                }
                if (description.isEmpty()) {
                    description = "Contact the hospital to learn more about " + title + ".";
                }
                int order = nextSiteContentOrder(connection, "site_specialties");
                try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO site_specialties "
                                + "(id, title, description, doctor, qualification, image_url, image_alt, icon, sort_order) "
                                + "VALUES (?, ?, ?, '', '', '', '', 'fa-stethoscope', ?)")) {
                    statement.setString(1, UUID.randomUUID().toString());
                    statement.setString(2, title);
                    statement.setString(3, description);
                    statement.setInt(4, order);
                    statement.executeUpdate();
                }
            } else if ("delete-specialty".equals(action)) {
                if (!deleteSiteContent(connection, "site_specialties", trimmedValue(body.get("id")))) {
                    return jsonError("The selected speciality was not found.");
                }
            } else if ("add-news".equals(action) || "update-news".equals(action)) {
                String id = trimmedValue(body.get("id"));
                String title = trimmedValue(body.get("title"));
                String imageAlt = trimmedValue(body.get("imageAlt"));
                if (title.isEmpty() || title.length() > 160 || imageAlt.length() > 255) {
                    return jsonError("News title is required and must be at most 160 characters.");
                }
                if ("add-news".equals(action)) {
                    savedImagePath = storeSiteImage(imageData);
                    int order = nextSiteContentOrder(connection, "site_news");
                    try (PreparedStatement statement = connection.prepareStatement(
                            "INSERT INTO site_news (id, title, image_url, image_alt, sort_order) VALUES (?, ?, ?, ?, ?)")) {
                        statement.setString(1, UUID.randomUUID().toString());
                        statement.setString(2, title);
                        statement.setString(3, savedImagePath);
                        statement.setString(4, imageAlt.isEmpty() ? title : imageAlt);
                        statement.setInt(5, order);
                        statement.executeUpdate();
                    }
                } else {
                    if (id.isEmpty()) {
                        return jsonError("Choose a news item to update.");
                    }
                    String imageUrl = getSiteImage(connection, "site_news", id);
                    if (imageUrl == null) {
                        return jsonError("The selected news item was not found.");
                    }
                    if (!imageData.isEmpty()) {
                        savedImagePath = storeSiteImage(imageData);
                        imageUrl = savedImagePath;
                    }
                    try (PreparedStatement statement = connection.prepareStatement(
                            "UPDATE site_news SET title = ?, image_url = ?, image_alt = ? WHERE id = ?")) {
                        statement.setString(1, title);
                        statement.setString(2, imageUrl);
                        statement.setString(3, imageAlt.isEmpty() ? title : imageAlt);
                        statement.setString(4, id);
                        statement.executeUpdate();
                    }
                }
            } else if ("delete-news".equals(action)) {
                if (!deleteSiteContent(connection, "site_news", trimmedValue(body.get("id")))) {
                    return jsonError("The selected news item was not found.");
                }
            } else {
                return jsonError("Unknown website content action.");
            }
        } catch (IllegalArgumentException | IOException e) {
            deleteDoctorPhotoQuietly(savedImagePath);
            return jsonError("Unable to save website image: " + e.getMessage());
        } catch (SQLException e) {
            deleteDoctorPhotoQuietly(savedImagePath);
            return jsonError("Unable to save website content: " + e.getMessage());
        }

        Map<String, String> response = new HashMap<>();
        response.put("success", "true");
        response.put("message", "Website content saved.");
        return response;
    }

    private static String storeSiteImage(String imageData) throws IOException {
        if (imageData.isEmpty() || !imageData.startsWith("data:image/")) {
            throw new IllegalArgumentException("Choose a PNG, JPEG, or GIF image no larger than 5 MB.");
        }
        return storeDoctorPhoto(imageData);
    }

    private static String getHeroImage(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT hero_image_url FROM site_settings WHERE id = 1");
             ResultSet result = statement.executeQuery()) {
            if (!result.next()) {
                throw new SQLException("Homepage settings could not be found.");
            }
            return result.getString("hero_image_url");
        }
    }

    private static String getSiteImage(Connection connection, String table, String id) throws SQLException {
        if (!"site_specialties".equals(table) && !"site_news".equals(table)) {
            throw new IllegalArgumentException("Unsupported website content table.");
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT image_url FROM " + table + " WHERE id = ?")) {
            statement.setString(1, id);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getString("image_url") : null;
            }
        }
    }

    private static int nextSiteContentOrder(Connection connection, String table) throws SQLException {
        if (!"site_specialties".equals(table) && !"site_news".equals(table)) {
            throw new IllegalArgumentException("Unsupported website content table.");
        }
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT COALESCE(MAX(sort_order), -1) + 1 FROM " + table)) {
            if (!result.next()) {
                throw new SQLException("Unable to determine website content order.");
            }
            return result.getInt(1);
        }
    }

    private static boolean deleteSiteContent(Connection connection, String table, String id) throws SQLException {
        if (!"site_specialties".equals(table) && !"site_news".equals(table)) {
            throw new IllegalArgumentException("Unsupported website content table.");
        }
        if (id.isEmpty()) {
            return false;
        }
        try (PreparedStatement statement = connection.prepareStatement("DELETE FROM " + table + " WHERE id = ?")) {
            statement.setString(1, id);
            return statement.executeUpdate() > 0;
        }
    }

    private static Map<String, String> manageDoctors(Map<String, String> body) {
        String sessionToken = trimmedValue(body.get("sessionToken"));
        SessionInfo session = SESSIONS.get(sessionToken);
        if (session == null || !"admin".equals(session.role)) {
            return jsonError("Administrator sign-in is required to manage doctors.");
        }

        String action = trimmedValue(body.get("action"));
        String doctorId = trimmedValue(body.get("doctorId"));
        if ("list-admins".equals(action)) {
            return listAdminAccounts(session);
        }
        if ("create-admin".equals(action)) {
            return createAdminAccount(body);
        }
        if ("update-admin".equals(action)) {
            return updateAdminAccount(body);
        }
        if ("delete-admin".equals(action)) {
            return deleteAdminAccount(body, session);
        }
        if ("list-pending-registrations".equals(action)) {
            return listPendingRegistrations();
        }
        if ("list-staff-doctor-accounts".equals(action)) {
            return listStaffDoctorAccounts();
        }
        if ("deactivate-staff-doctor".equals(action)) {
            return setStaffDoctorAccountStatus(body, "inactive");
        }
        if ("reactivate-staff-doctor".equals(action)) {
            return setStaffDoctorAccountStatus(body, "approved");
        }
        if ("approve-registration".equals(action)) {
            return reviewRegistration(body, "approved");
        }
        if ("reject-registration".equals(action)) {
            return reviewRegistration(body, "rejected");
        }

        synchronized (DOCTORS) {
            DoctorRecord previousDoctor = DOCTORS.get(doctorId);
            String savedPhotoPath = "";
            if ("add".equals(action)) {
                String name = trimmedValue(body.get("name"));
                String specialty = trimmedValue(body.get("specialty"));
                String consultationFee = trimmedValue(body.get("consultationFee"));
                String photoUrl = trimmedValue(body.get("photoUrl"));
                if (name.isEmpty() || name.length() > 120 || specialty.isEmpty() || specialty.length() > 120) {
                    return jsonError("Doctor name and specialty are required and must be at most 120 characters.");
                }
                BigDecimal fee;
                try {
                    fee = new BigDecimal(consultationFee.isEmpty() ? "0.00" : consultationFee).setScale(2, RoundingMode.HALF_UP);
                    if (fee.signum() < 0 || fee.precision() > 12) {
                        return jsonError("Consultation fee must be between INR 0 and INR 9,999,999,999.99.");
                    }
                } catch (NumberFormatException | ArithmeticException e) {
                    return jsonError("Consultation fee must be a valid amount.");
                }
                String storedPhoto;
                try {
                    storedPhoto = storeDoctorPhoto(photoUrl);
                    if (photoUrl.startsWith("data:")) {
                        savedPhotoPath = storedPhoto;
                    }
                } catch (IllegalArgumentException | IOException e) {
                    return jsonError("Unable to save doctor photo: " + e.getMessage());
                }
                doctorId = UUID.randomUUID().toString();
                DoctorRecord addedDoctor = new DoctorRecord(doctorId, name, specialty, fee, storedPhoto);
                String date = trimmedValue(body.get("date"));
                if (!date.isEmpty() && !isValidDate(date)) {
                    deleteDoctorPhotoQuietly(savedPhotoPath);
                    return jsonError("Please select a valid date for the doctor's availability.");
                }
                if (!date.isEmpty()) {
                    addedDoctor.availability.put(date, true);
                }
                DOCTORS.put(doctorId, addedDoctor);
            } else if ("update".equals(action)) {
                String name = trimmedValue(body.get("name"));
                String specialty = trimmedValue(body.get("specialty"));
                String consultationFee = trimmedValue(body.get("consultationFee"));
                String photoUrl = trimmedValue(body.get("photoUrl"));
                DoctorRecord doctor = DOCTORS.get(doctorId);
                if (doctor == null) {
                    return jsonError("The selected doctor was not found.");
                }
                String updatedName = name.isEmpty() ? doctor.name : name;
                String updatedSpecialty = specialty.isEmpty() ? doctor.specialty : specialty;
                BigDecimal fee = doctor.consultationFee;
                if (!consultationFee.isEmpty()) {
                    try {
                        fee = new BigDecimal(consultationFee).setScale(2, RoundingMode.HALF_UP);
                        if (fee.signum() < 0 || fee.precision() > 12) {
                            return jsonError("Consultation fee must be between INR 0 and INR 9,999,999,999.99.");
                        }
                    }
                    catch (NumberFormatException | ArithmeticException e) {
                        return jsonError("Consultation fee must be a valid amount.");
                    }
                }
                String updatedPhoto = doctor.photoUrl;
                if (!photoUrl.isEmpty()) {
                    try {
                        updatedPhoto = storeDoctorPhoto(photoUrl);
                        if (photoUrl.startsWith("data:")) {
                            savedPhotoPath = updatedPhoto;
                        }
                    } catch (IllegalArgumentException | IOException e) {
                        return jsonError("Unable to save doctor photo: " + e.getMessage());
                    }
                }
                DOCTORS.put(doctorId, new DoctorRecord(doctorId, updatedName, updatedSpecialty, fee, updatedPhoto));
            } else if ("remove".equals(action)) {
                if (DOCTORS.remove(doctorId) == null) {
                    return jsonError("The selected doctor was not found.");
                }
            } else if ("availability".equals(action)) {
                String date = trimmedValue(body.get("date"));
                String availableValue = trimmedValue(body.get("available"));
                DoctorRecord doctor = DOCTORS.get(doctorId);
                if (doctor == null) {
                    return jsonError("The selected doctor was not found.");
                }
                if (!isValidDate(date)) {
                    return jsonError("Please select a valid date.");
                }
                if (!"true".equalsIgnoreCase(availableValue) && !"false".equalsIgnoreCase(availableValue)) {
                    return jsonError("Availability must be marked present or absent.");
                }
                doctor.availability.put(date, Boolean.parseBoolean(availableValue));
            } else {
                return jsonError("Unknown doctor management action.");
            }

            try {
                saveDoctors();
            } catch (IOException e) {
                if ("add".equals(action)) {
                    DOCTORS.remove(doctorId);
                } else if ("remove".equals(action)) {
                    DOCTORS.put(doctorId, previousDoctor);
                } else if ("update".equals(action)) {
                    DOCTORS.put(doctorId, previousDoctor);
                }
                deleteDoctorPhotoQuietly(savedPhotoPath);
                return jsonError("Unable to save doctor changes: " + e.getMessage());
            }
        }

        Map<String, String> response = new HashMap<>();
        response.put("success", "true");
        response.put("message", "Doctor information saved.");
        return response;
    }

    private static String storeDoctorPhoto(String photoValue) throws IOException {
        if (photoValue.isEmpty() || !photoValue.startsWith("data:")) {
            if (photoValue.length() > 500) {
                throw new IllegalArgumentException("Photo path must be at most 500 characters.");
            }
            return photoValue;
        }

        Matcher matcher = Pattern.compile("^data:(image/(?:png|jpeg|gif));base64,([A-Za-z0-9+/]*={0,2})$")
                .matcher(photoValue);
        if (!matcher.matches() || matcher.group(2).length() > 7_000_000) {
            throw new IllegalArgumentException("Choose a PNG, JPEG, or GIF image no larger than 5 MB.");
        }

        byte[] imageBytes;
        try {
            imageBytes = Base64.getDecoder().decode(matcher.group(2));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("The selected photo is not valid base64 image data.", e);
        }
        if (imageBytes.length == 0 || imageBytes.length > 5 * 1024 * 1024
                || ImageIO.read(new ByteArrayInputStream(imageBytes)) == null) {
            throw new IllegalArgumentException("Choose a valid PNG, JPEG, or GIF image no larger than 5 MB.");
        }

        String extension = switch (matcher.group(1)) {
            case "image/png" -> "png";
            case "image/jpeg" -> "jpg";
            case "image/gif" -> "gif";
            default -> throw new IllegalArgumentException("Unsupported doctor photo format.");
        };
        String filename = UUID.randomUUID() + "." + extension;
        Files.createDirectories(DOCTOR_PHOTOS_DIR);
        Files.write(DOCTOR_PHOTOS_DIR.resolve(filename), imageBytes);
        return "data/doctor-photos/" + filename;
    }

    private static void deleteDoctorPhotoQuietly(String photoPath) {
        if (photoPath == null || !photoPath.startsWith("data/doctor-photos/")) {
            return;
        }
        try {
            Files.deleteIfExists(Paths.get(photoPath));
        } catch (IOException e) {
            System.err.println("Unable to clean up doctor photo " + photoPath + ": " + e.getMessage());
        }
    }

    private static boolean isValidDate(String date) {
        try {
            LocalDate.parse(date);
            return true;
        } catch (DateTimeParseException e) {
            return false;
        }
    }

    private static Map<String, String> jsonError(String message) {
        Map<String, String> response = new HashMap<>();
        response.put("success", "false");
        response.put("message", message);
        return response;
    }

    private static String trimmedValue(String value) {
        return value == null ? "" : value.trim();
    }

    private static String normalizePhone(String value) {
        if (value == null) {
            return "";
        }

        String digits = value.replaceAll("\\D+", "");
        if (digits.length() > 10 && (digits.startsWith("91") || digits.startsWith("1"))) {
            return digits.startsWith("91") ? digits.substring(2) : digits.substring(1);
        }
        return digits;
    }

    private static String toE164(String phoneNumber) {
        if (phoneNumber == null || phoneNumber.isBlank()) {
            return "";
        }

        String digits = phoneNumber.replaceAll("\\D+", "");
        if (digits.isEmpty()) {
            return "";
        }

        if (digits.length() == 10) {
            return "+91" + digits;
        }

        if (digits.length() == 11 && digits.startsWith("1")) {
            return "+" + digits;
        }

        if (digits.length() == 12 && digits.startsWith("91")) {
            return "+" + digits;
        }

        if (digits.startsWith("+") || digits.startsWith("00")) {
            return "+" + digits.replaceFirst("^00", "").replace("+", "");
        }

        return "+" + digits;
    }

    private static String toJson(String key, String value) {
        return "{\"" + key + "\":\"" + escape(value) + "\"}";
    }

    private static String toJsonArray(List<Map<String, Object>> records) {
        if (records.isEmpty()) {
            return "[]";
        }

        StringBuilder builder = new StringBuilder("[");
        for (int i = 0; i < records.size(); i++) {
            Map<String, Object> item = records.get(i);
            builder.append("{");
            boolean first = true;
            for (Map.Entry<String, Object> entry : item.entrySet()) {
                if (!first) builder.append(",");
                builder.append("\"").append(entry.getKey()).append("\":\"").append(escape(String.valueOf(entry.getValue()))).append("\"");
                first = false;
            }
            builder.append("}");
            if (i < records.size() - 1) builder.append(",");
        }
        builder.append("]");
        return builder.toString();
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder escaped = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            switch (character) {
                case '\\':
                    escaped.append("\\\\");
                    break;
                case '"':
                    escaped.append("\\\"");
                    break;
                case '\n':
                    escaped.append("\\n");
                    break;
                case '\r':
                    escaped.append("\\r");
                    break;
                case '\t':
                    escaped.append("\\t");
                    break;
                case '\b':
                    escaped.append("\\b");
                    break;
                case '\f':
                    escaped.append("\\f");
                    break;
                default:
                    if (character < 0x20) {
                        escaped.append(String.format("\\u%04x", (int) character));
                    } else {
                        escaped.append(character);
                    }
            }
        }
        return escaped.toString();
    }

    private static void sendJson(HttpExchange exchange, int status, String json) throws IOException {
        byte[] data = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
        exchange.getResponseHeaders().add("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().add("Access-Control-Allow-Methods", "GET,POST,OPTIONS");
        exchange.getResponseHeaders().add("Access-Control-Allow-Headers", "Content-Type");
        exchange.sendResponseHeaders(status, data.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(data);
        }
    }

    private static abstract class JsonHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 200, "{}");
                return;
            }

            Map<String, String> body = new HashMap<>();
            if (exchange.getRequestMethod().equalsIgnoreCase("POST") || exchange.getRequestMethod().equalsIgnoreCase("PUT")) {
                String requestBody = readBody(exchange);
                body = parseJsonMap(requestBody);
            } else if (exchange.getRequestMethod().equalsIgnoreCase("GET")) {
                String query = exchange.getRequestURI().getRawQuery();
                body = parseQueryString(query);
            }

            Map<String, String> response = handleRequest(body);
            sendJson(exchange, response.containsKey("success") && "false".equalsIgnoreCase(response.get("success")) ? 400 : 200, toJsonResponse(response));
        }

        protected abstract Map<String, String> handleRequest(Map<String, String> body);

        private static String readBody(HttpExchange exchange) throws IOException {
            InputStream input = exchange.getRequestBody();
            byte[] bytes = input.readAllBytes();
            return new String(bytes, StandardCharsets.UTF_8);
        }

        private static Map<String, String> parseQueryString(String query) {
            Map<String, String> result = new HashMap<>();
            if (query == null || query.isEmpty()) {
                return result;
            }
            String[] pairs = query.split("&");
            for (String pair : pairs) {
                String[] keyValue = pair.split("=", 2);
                if (keyValue.length == 2) {
                    result.put(keyValue[0], keyValue[1]);
                }
            }
            return result;
        }

        private static Map<String, String> parseJsonMap(String rawJson) {
            Map<String, String> result = new HashMap<>();
            if (rawJson == null || rawJson.isBlank()) {
                return result;
            }

            String text = rawJson.trim();
            if (text.startsWith("{") && text.endsWith("}")) {
                text = text.substring(1, text.length() - 1).trim();
            }
            if (text.isEmpty()) {
                return result;
            }

            int index = 0;
            while (index < text.length()) {
                while (index < text.length() && Character.isWhitespace(text.charAt(index))) {
                    index++;
                }
                if (index >= text.length() || text.charAt(index) == '}') {
                    break;
                }
                if (text.charAt(index) != '"') {
                    index++;
                    continue;
                }

                int keyStart = index + 1;
                int keyEnd = keyStart;
                while (keyEnd < text.length()) {
                    char c = text.charAt(keyEnd);
                    if (c == '\\' && keyEnd + 1 < text.length()) {
                        keyEnd += 2;
                        continue;
                    }
                    if (c == '"') {
                        break;
                    }
                    keyEnd++;
                }
                String key = unescapeJsonString(text.substring(keyStart, keyEnd));
                index = keyEnd + 1;

                while (index < text.length() && Character.isWhitespace(text.charAt(index))) {
                    index++;
                }
                if (index < text.length() && text.charAt(index) == ':') {
                    index++;
                }
                while (index < text.length() && Character.isWhitespace(text.charAt(index))) {
                    index++;
                }

                String value;
                if (index < text.length() && text.charAt(index) == '"') {
                    index++;
                    StringBuilder valueBuilder = new StringBuilder();
                    while (index < text.length()) {
                        char c = text.charAt(index);
                        if (c == '\\' && index + 1 < text.length()) {
                            char escaped = text.charAt(index + 1);
                            switch (escaped) {
                                case '"':
                                    valueBuilder.append('"');
                                    break;
                                case '\\':
                                    valueBuilder.append('\\');
                                    break;
                                case '/':
                                    valueBuilder.append('/');
                                    break;
                                case 'b':
                                    valueBuilder.append('\b');
                                    break;
                                case 'f':
                                    valueBuilder.append('\f');
                                    break;
                                case 'n':
                                    valueBuilder.append('\n');
                                    break;
                                case 'r':
                                    valueBuilder.append('\r');
                                    break;
                                case 't':
                                    valueBuilder.append('\t');
                                    break;
                                default:
                                    valueBuilder.append(escaped);
                                    break;
                            }
                            index += 2;
                            continue;
                        }
                        if (c == '"') {
                            break;
                        }
                        valueBuilder.append(c);
                        index++;
                    }
                    value = valueBuilder.toString();
                    if (index < text.length() && text.charAt(index) == '"') {
                        index++;
                    }
                } else {
                    StringBuilder valueBuilder = new StringBuilder();
                    while (index < text.length() && text.charAt(index) != ',' && text.charAt(index) != '}') {
                        valueBuilder.append(text.charAt(index));
                        index++;
                    }
                    value = valueBuilder.toString().trim();
                }

                result.put(key, value);
                while (index < text.length() && text.charAt(index) == ',') {
                    index++;
                }
            }

            return result;
        }

        private static String unescapeJsonString(String value) {
            if (value == null) {
                return "";
            }

            StringBuilder builder = new StringBuilder();
            for (int i = 0; i < value.length(); i++) {
                char ch = value.charAt(i);
                if (ch == '\\' && i + 1 < value.length()) {
                    char next = value.charAt(++i);
                    switch (next) {
                        case '"':
                            builder.append('"');
                            break;
                        case '\\':
                            builder.append('\\');
                            break;
                        case '/':
                            builder.append('/');
                            break;
                        case 'b':
                            builder.append('\b');
                            break;
                        case 'f':
                            builder.append('\f');
                            break;
                        case 'n':
                            builder.append('\n');
                            break;
                        case 'r':
                            builder.append('\r');
                            break;
                        case 't':
                            builder.append('\t');
                            break;
                        default:
                            builder.append(next);
                            break;
                    }
                } else {
                    builder.append(ch);
                }
            }
            return builder.toString();
        }

        private static String toJsonResponse(Map<String, String> map) {
            StringBuilder builder = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<String, String> entry : map.entrySet()) {
                if (!first) builder.append(",");
                builder.append("\"").append(entry.getKey()).append("\":\"").append(escape(entry.getValue())).append("\"");
                first = false;
            }
            builder.append("}");
            return builder.toString();
        }
    }

    private static final class UserAccount {
        private final String userId;
        private String name;
        private String email;
        private final String phone;
        private String password;
        private final String role;
        private String approvalStatus;

        UserAccount(String userId, String name, String email, String phone, String password, String role) {
            this(userId, name, email, phone, password, role, "approved");
        }

        UserAccount(String userId, String name, String email, String phone, String password, String role,
                    String approvalStatus) {
            this.userId = userId;
            this.name = name;
            this.email = email;
            this.phone = normalizePhone(phone);
            this.password = password;
            this.role = role;
            this.approvalStatus = approvalStatus == null ? "approved" : approvalStatus;
        }
    }

    private static final class DoctorRecord {
        private final String id;
        private final String name;
        private final String specialty;
        private final BigDecimal consultationFee;
        private final String photoUrl;
        private final Map<String, Boolean> availability = new ConcurrentHashMap<>();

        DoctorRecord(String id, String name, String specialty) {
            this(id, name, specialty, BigDecimal.ZERO, "");
        }

        DoctorRecord(String id, String name, String specialty, BigDecimal consultationFee, String photoUrl) {
            this.id = id;
            this.name = name;
            this.specialty = specialty;
            this.consultationFee = consultationFee == null ? BigDecimal.ZERO : consultationFee.setScale(2, RoundingMode.HALF_UP);
            this.photoUrl = photoUrl == null ? "" : photoUrl;
        }
    }

    private static final class ResetRequest {
        private final String userId;
        private final String role;
        private final String name;
        private final String phone;
        private final String email;
        private final String otp;
        private final long expiry;

        ResetRequest(String userId, String role, String name, String phone, String email, String otp, long expiry) {
            this.userId = userId;
            this.role = role;
            this.name = name;
            this.phone = phone;
            this.email = email;
            this.otp = otp;
            this.expiry = expiry;
        }
    }
}
