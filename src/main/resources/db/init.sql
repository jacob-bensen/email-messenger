-- Bootstrap the local development database.
-- Run as the postgres superuser from the repo root:
--
--   psql -U postgres -f src/main/resources/db/init.sql
--
-- The \connect below switches to the new database before granting schema
-- privileges: on PostgreSQL 15+ the public schema is owned per-database,
-- so granting from the postgres database has no effect on this one.

create database email_messenger;

create user email_messenger_app with password 'password'; --change this
GRANT ALL PRIVILEGES ON DATABASE email_messenger TO email_messenger_app;

\connect email_messenger

GRANT CREATE, USAGE ON SCHEMA public TO email_messenger_app;
