-- The shows of one day (GET /api/v1/showtimes?date=) are read by start time alone. Both existing indexes start with
-- the screen or the movie, so without this one the query reads every show ever scheduled.
CREATE INDEX idx_showtime_start ON showtime (start_time);
