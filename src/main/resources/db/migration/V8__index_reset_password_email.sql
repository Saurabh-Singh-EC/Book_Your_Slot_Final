-- Every reset request deletes that email's earlier links, and every completed reset deletes them again. Without an
-- index each of these deletes reads the whole table, which keeps every link never used.
CREATE INDEX idx_reset_password_email ON reset_password (email);
