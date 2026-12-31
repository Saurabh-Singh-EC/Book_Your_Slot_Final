-- A wide picture for the front end's home page slider; the poster is upright. Optional: existing movies keep null.
ALTER TABLE movie ADD COLUMN banner_url VARCHAR(500) NULL AFTER poster_url;
