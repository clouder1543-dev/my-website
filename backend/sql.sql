create database hospital_management;
USE hospital_management;

SELECT user_id, role, name, email FROM users;
SELECT id, name, specialty FROM doctors;
SELECT doctor_id, availability_date, is_available FROM doctor_availability;
SELECT id, name, appointment_date, status FROM appointments;
SELECT id, appointment_id, amount, paid_date, method FROM payments;

SHOW DATABASES;