-- FinPilot AI — one-time local PostgreSQL setup (run as an administrator role, e.g. `postgres`).
--
-- Scope — touches ONLY these objects and is safe to re-run (idempotent, nothing is ever dropped):
--   * role      finpilot_app   LOGIN, NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS
--   * database  finpilot_dev   owned by finpilot_app (used when running the app)
--   * database  finpilot_test  owned by finpilot_app (wiped and re-migrated by integration tests)
-- It never drops or alters any other role, database or server setting.
--
-- Re-running: creates whatever is missing, re-applies the least-privilege role attributes and
-- re-sets finpilot_app's password to the current .env value. Existing data is untouched.
--
-- Password handling: read from the FINPILOT_DB_PASSWORD environment variable (psql \getenv), so it is
-- never on a command line, on screen or in this file. Error output is kept terse and statement
-- logging is suppressed for this session so a failing statement cannot write it to the server log.
-- PostgreSQL stores it as a SCRAM-SHA-256 hash.
-- Run via scripts\db\setup-local-databases.ps1, which loads the value from the git-ignored .env file.

\set ON_ERROR_STOP on
\set ECHO none
\set QUIET on
\set VERBOSITY terse
\set SHOW_CONTEXT never

-- Session-only settings (they do not change postgresql.conf or other sessions).
SET log_statement = 'none';
SET log_min_error_statement = 'panic';
SET log_min_duration_statement = -1;
SET password_encryption = 'scram-sha-256';

-- 0) Guard rails: correct server, superuser connection, password present.
SELECT current_setting('server_version_num')::int / 10000 AS server_major,
       current_setting('port') AS server_port \gset
\echo 'Connected to PostgreSQL major version' :server_major 'on port' :server_port
DO $$
BEGIN
    IF current_setting('server_version_num')::int / 10000 <> 18 THEN
        RAISE EXCEPTION 'Expected PostgreSQL 18, found %', current_setting('server_version');
    END IF;
    IF current_setting('port') <> '5432' THEN
        RAISE EXCEPTION 'Expected port 5432, found %', current_setting('port');
    END IF;
END $$;

\getenv app_password FINPILOT_DB_PASSWORD
\if :{?app_password}
\else
  \set app_password ''
\endif
SELECT length(:'app_password') >= 12 AS password_ok \gset
\if :password_ok
\else
  DO $$ BEGIN RAISE EXCEPTION 'FINPILOT_DB_PASSWORD is missing or shorter than 12 characters'; END $$;
\endif

-- Refuse to touch databases with these names that belong to someone else.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_database d
               WHERE d.datname IN ('finpilot_dev', 'finpilot_test')
                 AND pg_get_userbyid(d.datdba) <> 'finpilot_app') THEN
        RAISE EXCEPTION 'A finpilot_dev/finpilot_test database exists with a different owner; aborting without changes';
    END IF;
END $$;

-- 1) Application role: create if missing; always (re)apply least-privilege attributes and password.
SELECT 'CREATE ROLE finpilot_app'
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'finpilot_app') \gexec

SELECT format('ALTER ROLE finpilot_app WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD %L',
              :'app_password') \gexec
\unset app_password

-- 2) Databases (CREATE DATABASE cannot run inside a DO block, hence \gexec).
SELECT 'CREATE DATABASE finpilot_dev OWNER finpilot_app ENCODING ''UTF8'' TEMPLATE template0'
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'finpilot_dev') \gexec

SELECT 'CREATE DATABASE finpilot_test OWNER finpilot_app ENCODING ''UTF8'' TEMPLATE template0'
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'finpilot_test') \gexec

-- 3) Only finpilot_app (and superusers) may connect to the FinPilot databases.
REVOKE CONNECT, TEMPORARY ON DATABASE finpilot_dev FROM PUBLIC;
REVOKE CONNECT, TEMPORARY ON DATABASE finpilot_test FROM PUBLIC;
GRANT CONNECT, TEMPORARY ON DATABASE finpilot_dev TO finpilot_app;
GRANT CONNECT, TEMPORARY ON DATABASE finpilot_test TO finpilot_app;

\set QUIET off
\echo 'FinPilot role and databases are ready:'
SELECT r.rolname AS role, r.rolcanlogin AS can_login, r.rolsuper AS superuser,
       r.rolcreatedb AS create_db, r.rolcreaterole AS create_role
FROM pg_roles r WHERE r.rolname = 'finpilot_app';
SELECT datname AS database, pg_get_userbyid(datdba) AS owner
FROM pg_database WHERE datname IN ('finpilot_dev', 'finpilot_test') ORDER BY datname;
