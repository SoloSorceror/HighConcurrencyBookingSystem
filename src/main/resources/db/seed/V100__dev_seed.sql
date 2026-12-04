-- Dev-only seed data (loaded when spring.profiles.active includes 'dev').
-- Credentials for local testing:
--   ADMIN: admin@ticketbooking.com / Admin@123
--   USER : rahul@example.com / User@123

INSERT INTO users (id, name, email, password_hash, role) VALUES
    (1, 'System Admin', 'admin@ticketbooking.com', '$2a$10$iWKQYaxd/7RmklYfF.VYIuq3.7l8ApqoFVQg2Z7V/HykITZG9.6le', 'ADMIN'),
    (2, 'Rahul Sharma', 'rahul@example.com', '$2a$10$CO4tsU5qs0VMkPlThVf.OOEInxx1hkqAf8DgqiviafGZkKxT8gmbq', 'USER');

INSERT INTO cities (id, name, state) VALUES
    (1, 'Mumbai', 'Maharashtra'),
    (2, 'Bengaluru', 'Karnataka'),
    (3, 'Delhi', 'Delhi');

INSERT INTO theatres (id, city_id, name, address) VALUES
    (1, 1, 'PVR ICON Phoenix Palladium', 'Lower Parel, Mumbai'),
    (2, 2, 'INOX Megaplex Mall of Asia', 'Byatarayanapura, Bengaluru');

INSERT INTO screens (id, theatre_id, name, total_seats) VALUES
    (1, 1, 'Audi 1 - IMAX', 30),
    (2, 2, 'Audi 1 - Dolby Atmos', 20);

-- Screen 1: 30 physical seats (10 REGULAR A, 10 REGULAR B, 6 PREMIUM C, 4 RECLINER D)
INSERT INTO seats (screen_id, row_label, seat_number, seat_type) VALUES
    (1, 'A', 1, 'REGULAR'), (1, 'A', 2, 'REGULAR'), (1, 'A', 3, 'REGULAR'), (1, 'A', 4, 'REGULAR'), (1, 'A', 5, 'REGULAR'),
    (1, 'A', 6, 'REGULAR'), (1, 'A', 7, 'REGULAR'), (1, 'A', 8, 'REGULAR'), (1, 'A', 9, 'REGULAR'), (1, 'A', 10, 'REGULAR'),
    (1, 'B', 1, 'REGULAR'), (1, 'B', 2, 'REGULAR'), (1, 'B', 3, 'REGULAR'), (1, 'B', 4, 'REGULAR'), (1, 'B', 5, 'REGULAR'),
    (1, 'B', 6, 'REGULAR'), (1, 'B', 7, 'REGULAR'), (1, 'B', 8, 'REGULAR'), (1, 'B', 9, 'REGULAR'), (1, 'B', 10, 'REGULAR'),
    (1, 'C', 1, 'PREMIUM'), (1, 'C', 2, 'PREMIUM'), (1, 'C', 3, 'PREMIUM'), (1, 'C', 4, 'PREMIUM'), (1, 'C', 5, 'PREMIUM'), (1, 'C', 6, 'PREMIUM'),
    (1, 'D', 1, 'RECLINER'), (1, 'D', 2, 'RECLINER'), (1, 'D', 3, 'RECLINER'), (1, 'D', 4, 'RECLINER');

-- Screen 2: 20 physical seats (10 REGULAR A, 6 PREMIUM B, 4 RECLINER C)
INSERT INTO seats (screen_id, row_label, seat_number, seat_type) VALUES
    (2, 'A', 1, 'REGULAR'), (2, 'A', 2, 'REGULAR'), (2, 'A', 3, 'REGULAR'), (2, 'A', 4, 'REGULAR'), (2, 'A', 5, 'REGULAR'),
    (2, 'A', 6, 'REGULAR'), (2, 'A', 7, 'REGULAR'), (2, 'A', 8, 'REGULAR'), (2, 'A', 9, 'REGULAR'), (2, 'A', 10, 'REGULAR'),
    (2, 'B', 1, 'PREMIUM'), (2, 'B', 2, 'PREMIUM'), (2, 'B', 3, 'PREMIUM'), (2, 'B', 4, 'PREMIUM'), (2, 'B', 5, 'PREMIUM'), (2, 'B', 6, 'PREMIUM'),
    (2, 'C', 1, 'RECLINER'), (2, 'C', 2, 'RECLINER'), (2, 'C', 3, 'RECLINER'), (2, 'C', 4, 'RECLINER');

INSERT INTO movies (id, title, language, genre, duration_mins, release_date) VALUES
    (1, 'Interstellar', 'English', 'Sci-Fi', 169, '2014-11-07'),
    (2, 'Dune: Part Two', 'English', 'Sci-Fi', 166, '2024-03-01');

-- 3 future non-overlapping shows relative to current UTC time
INSERT INTO shows (id, movie_id, screen_id, start_time, end_time, status) VALUES
    (1, 1, 1, DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 1 DAY),
        DATE_ADD(DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 1 DAY), INTERVAL 169 MINUTE), 'ACTIVE'),
    (2, 2, 1, DATE_ADD(DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 1 DAY), INTERVAL 4 HOUR),
        DATE_ADD(DATE_ADD(DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 1 DAY), INTERVAL 4 HOUR), INTERVAL 166 MINUTE), 'ACTIVE'),
    (3, 1, 2, DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 2 DAY),
        DATE_ADD(DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 2 DAY), INTERVAL 169 MINUTE), 'ACTIVE');

-- Auto-populate show_seats for all seeded shows (30 + 30 + 20 = 80 rows)
INSERT INTO show_seats (show_id, seat_id, price, status, booking_id)
SELECT sh.id,
       s.id,
       CASE s.seat_type
           WHEN 'REGULAR' THEN 250.00
           WHEN 'PREMIUM' THEN 400.00
           WHEN 'RECLINER' THEN 650.00
       END,
       'AVAILABLE',
       NULL
FROM shows sh
JOIN seats s ON s.screen_id = sh.screen_id;
