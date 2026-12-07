CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE roles (
    code varchar(20) PRIMARY KEY
);
INSERT INTO roles VALUES ('CUSTOMER'), ('SALON_OWNER'), ('ADMIN');

CREATE TABLE users (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    role_code varchar(20) NOT NULL REFERENCES roles(code),
    email varchar(254) NOT NULL UNIQUE CHECK (email = lower(email)),
    display_name varchar(100) NOT NULL,
    password_hash varchar(60) NOT NULL,
    enabled boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE refresh_tokens (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash varchar(64) NOT NULL,
    expires_at timestamptz NOT NULL,
    revoked_at timestamptz
);
CREATE INDEX refresh_tokens_user_idx ON refresh_tokens(user_id);
CREATE INDEX refresh_tokens_expiry_idx ON refresh_tokens(expires_at);

CREATE TABLE salons (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id uuid NOT NULL REFERENCES users(id),
    name varchar(140) NOT NULL,
    description varchar(2000) NOT NULL DEFAULT '',
    address varchar(300) NOT NULL,
    city varchar(100) NOT NULL,
    latitude double precision CHECK (latitude BETWEEN -90 AND 90),
    longitude double precision CHECK (longitude BETWEEN -180 AND 180),
    timezone varchar(100) NOT NULL,
    currency char(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    verification_status varchar(20) NOT NULL DEFAULT 'PENDING'
        CHECK (verification_status IN ('PENDING', 'VERIFIED', 'REJECTED', 'SUSPENDED')),
    CHECK ((latitude IS NULL) = (longitude IS NULL))
);
CREATE INDEX salons_owner_idx ON salons(owner_id);
CREATE INDEX salons_discovery_idx ON salons(verification_status, lower(city), id);

CREATE TABLE categories (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    name varchar(100) NOT NULL UNIQUE
);
INSERT INTO categories(name) VALUES ('Hair'), ('Nails'), ('Skin'), ('Grooming'), ('Wellness');

CREATE TABLE services (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    salon_id uuid NOT NULL REFERENCES salons(id),
    category_id uuid NOT NULL REFERENCES categories(id),
    name varchar(140) NOT NULL,
    description varchar(1500) NOT NULL DEFAULT '',
    price_minor integer NOT NULL CHECK (price_minor >= 0),
    duration_minutes integer NOT NULL CHECK (duration_minutes BETWEEN 5 AND 720),
    active boolean NOT NULL DEFAULT true,
    UNIQUE (id, salon_id)
);
CREATE INDEX services_salon_idx ON services(salon_id);
CREATE INDEX services_category_idx ON services(category_id);

CREATE TABLE staff (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    salon_id uuid NOT NULL REFERENCES salons(id),
    display_name varchar(100) NOT NULL,
    active boolean NOT NULL DEFAULT true,
    UNIQUE (id, salon_id)
);
CREATE INDEX staff_salon_idx ON staff(salon_id);

CREATE TABLE staff_services (
    staff_id uuid NOT NULL,
    service_id uuid NOT NULL,
    salon_id uuid NOT NULL,
    PRIMARY KEY (staff_id, service_id),
    FOREIGN KEY (staff_id, salon_id) REFERENCES staff(id, salon_id),
    FOREIGN KEY (service_id, salon_id) REFERENCES services(id, salon_id)
);
CREATE INDEX staff_services_service_idx ON staff_services(service_id, staff_id);

CREATE TABLE working_hours (
    salon_id uuid NOT NULL REFERENCES salons(id),
    weekday smallint NOT NULL CHECK (weekday BETWEEN 1 AND 7),
    opens_at time NOT NULL,
    closes_at time NOT NULL,
    PRIMARY KEY (salon_id, weekday),
    CHECK (opens_at < closes_at)
);

CREATE TABLE staff_availability (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    staff_id uuid NOT NULL REFERENCES staff(id),
    starts_at timestamptz NOT NULL,
    ends_at timestamptz NOT NULL,
    available boolean NOT NULL,
    CHECK (starts_at < ends_at),
    EXCLUDE USING gist (staff_id WITH =, tstzrange(starts_at, ends_at, '[)') WITH &&)
);

CREATE TABLE bookings (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    customer_id uuid NOT NULL REFERENCES users(id),
    salon_id uuid NOT NULL REFERENCES salons(id),
    staff_id uuid NOT NULL,
    starts_at timestamptz NOT NULL,
    ends_at timestamptz NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'CONFIRMED'
        CHECK (status IN ('CONFIRMED', 'CANCELLED', 'COMPLETED', 'NO_SHOW')),
    currency char(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    created_at timestamptz NOT NULL DEFAULT now(),
    CHECK (starts_at < ends_at),
    UNIQUE (id, salon_id),
    FOREIGN KEY (staff_id, salon_id) REFERENCES staff(id, salon_id),
    CONSTRAINT bookings_staff_no_overlap EXCLUDE USING gist
        (staff_id WITH =, tstzrange(starts_at, ends_at, '[)') WITH &&)
        WHERE (status IN ('CONFIRMED', 'COMPLETED', 'NO_SHOW'))
);
CREATE INDEX bookings_customer_time_idx ON bookings(customer_id, starts_at DESC);
CREATE INDEX bookings_salon_time_idx ON bookings(salon_id, starts_at DESC);

CREATE TABLE booking_items (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id uuid NOT NULL,
    salon_id uuid NOT NULL,
    service_id uuid NOT NULL,
    service_name varchar(140) NOT NULL,
    price_minor integer NOT NULL CHECK (price_minor >= 0),
    duration_minutes integer NOT NULL CHECK (duration_minutes BETWEEN 5 AND 720),
    FOREIGN KEY (booking_id, salon_id) REFERENCES bookings(id, salon_id) ON DELETE CASCADE,
    FOREIGN KEY (service_id, salon_id) REFERENCES services(id, salon_id)
);
CREATE INDEX booking_items_booking_idx ON booking_items(booking_id);

CREATE TABLE payments (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id uuid NOT NULL REFERENCES bookings(id),
    provider_reference varchar(160) UNIQUE,
    status varchar(20) NOT NULL CHECK (status IN ('PENDING', 'SUCCEEDED', 'FAILED', 'REFUNDED')),
    amount_minor bigint NOT NULL CHECK (amount_minor >= 0),
    currency char(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX payments_booking_idx ON payments(booking_id);

CREATE TABLE reviews (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id uuid NOT NULL UNIQUE REFERENCES bookings(id),
    rating smallint NOT NULL CHECK (rating BETWEEN 1 AND 5),
    body varchar(2000) NOT NULL DEFAULT '',
    hidden boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE complaints (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id uuid NOT NULL REFERENCES bookings(id),
    reporter_id uuid NOT NULL REFERENCES users(id),
    body varchar(2000) NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'RESOLVED')),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX complaints_status_idx ON complaints(status, created_at);

CREATE TABLE favorites (
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    salon_id uuid NOT NULL REFERENCES salons(id) ON DELETE CASCADE,
    PRIMARY KEY (user_id, salon_id)
);

CREATE TABLE notifications (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    booking_id uuid REFERENCES bookings(id),
    message varchar(500) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    read_at timestamptz
);
CREATE INDEX notifications_user_idx ON notifications(user_id, created_at DESC);
