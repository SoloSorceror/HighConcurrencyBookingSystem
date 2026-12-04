const TOKEN_STORAGE_KEY = 'cinelock_token';

export class ApiError extends Error {
  constructor(status, errorCode, message, details = []) {
    super(message || `Request failed with status ${status}`);
    this.status = status;
    this.errorCode = errorCode || 'HTTP_ERROR';
    this.details = details;
  }
}

export function generateIdempotencyKey(prefix = 'req') {
  if (typeof crypto !== 'undefined' && crypto.randomUUID) {
    return `${prefix}-${crypto.randomUUID()}`;
  }
  return `${prefix}-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
}

async function request(method, path, { body, headers = {}, auth = true } = {}) {
  const finalHeaders = { ...headers };
  if (auth) {
    const token = localStorage.getItem(TOKEN_STORAGE_KEY);
    if (token) {
      finalHeaders.Authorization = `Bearer ${token}`;
    }
  }
  if (body !== undefined) {
    finalHeaders['Content-Type'] = 'application/json';
  }

  const res = await fetch(path, {
    method,
    headers: finalHeaders,
    body: body !== undefined ? JSON.stringify(body) : undefined
  });

  const text = await res.text();
  let data = null;
  if (text) {
    try {
      data = JSON.parse(text);
    } catch {
      data = { message: text };
    }
  }

  if (!res.ok) {
    throw new ApiError(
      res.status,
      data?.errorCode || `HTTP_${res.status}`,
      data?.message || `HTTP ${res.status} error`,
      data?.details || []
    );
  }

  return data;
}

// Auth
export const loginUser = (payload) =>
  request('POST', '/api/v1/auth/login', { body: payload, auth: false });

export const signupUser = (payload) =>
  request('POST', '/api/v1/auth/signup', { body: payload, auth: false });

// Public Catalog
export const getCities = () => request('GET', '/api/v1/cities', { auth: false });

export const getTheatres = (cityId) =>
  request('GET', `/api/v1/cities/${cityId}/theatres`, { auth: false });

export const getMovies = (cityId) =>
  request('GET', `/api/v1/cities/${cityId}/movies`, { auth: false });

export const getShows = ({ cityId, date, movieId, theatreId }) => {
  const params = new URLSearchParams({ cityId: String(cityId), date });
  if (movieId) params.set('movieId', String(movieId));
  if (theatreId) params.set('theatreId', String(theatreId));
  return request('GET', `/api/v1/shows?${params.toString()}`, { auth: false });
};

export const getSeatMap = (showId) =>
  request('GET', `/api/v1/shows/${showId}/seats`, { auth: false });

// Bookings & Payments
export const holdSeats = (payload, idempotencyKey) =>
  request('POST', '/api/v1/bookings/hold', {
    body: payload,
    headers: { 'Idempotency-Key': idempotencyKey }
  });

export const releaseBooking = (bookingId) =>
  request('POST', `/api/v1/bookings/${bookingId}/release`);

export const payBooking = (bookingId, payload, idempotencyKey) =>
  request('POST', `/api/v1/bookings/${bookingId}/pay`, {
    body: payload,
    headers: { 'Idempotency-Key': idempotencyKey }
  });

export const cancelBooking = (bookingId) =>
  request('POST', `/api/v1/bookings/${bookingId}/cancel`);

export const getMyBookings = () => request('GET', '/api/v1/bookings/my');

export const getBookingById = (bookingId) =>
  request('GET', `/api/v1/bookings/${bookingId}`);

// Admin Catalog
export const getAdminMovies = () => request('GET', '/api/v1/admin/movies');

export const getAdminScreens = (theatreId) =>
  request('GET', `/api/v1/admin/theatres/${theatreId}/screens`);

export const getAdminScreenShows = (screenId) =>
  request('GET', `/api/v1/admin/screens/${screenId}/shows`);

export const createCity = (payload) =>
  request('POST', '/api/v1/admin/cities', { body: payload });

export const createTheatre = (payload) =>
  request('POST', '/api/v1/admin/theatres', { body: payload });

export const createScreen = (payload) =>
  request('POST', '/api/v1/admin/screens', { body: payload });

export const createMovie = (payload) =>
  request('POST', '/api/v1/admin/movies', { body: payload });

export const createShow = (payload) =>
  request('POST', '/api/v1/admin/shows', { body: payload });
