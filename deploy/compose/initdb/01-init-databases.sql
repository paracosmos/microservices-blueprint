-- Postgres bootstrap for the local compose stack.
-- Runs once on first container start (empty data dir) via /docker-entrypoint-initdb.d.
-- Creates one logical database + owning role per service. Table DDL is NOT created here;
-- Flyway performs it when user/board start (classpath:db/migration/<svc>/postgres).
--
-- Credentials below must match the APP__DATABASE__URL values in deploy/compose/dev.yml.
-- Passwords are placeholders for local development only.

-- user service ------------------------------------------------------------------
CREATE ROLE userservice WITH LOGIN PASSWORD 'userservice';
CREATE DATABASE userdb OWNER userservice;
GRANT ALL PRIVILEGES ON DATABASE userdb TO userservice;

-- board service -----------------------------------------------------------------
CREATE ROLE boardservice WITH LOGIN PASSWORD 'boardservice';
CREATE DATABASE boarddb OWNER boardservice;
GRANT ALL PRIVILEGES ON DATABASE boarddb TO boardservice;

-- Flyway uses the public schema (default-schema: public). The database owner already
-- owns the public schema in Postgres 15+, so no extra schema grant is required.
