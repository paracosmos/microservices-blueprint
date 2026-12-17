-- One database and owner per service (database-per-service), the same as the
-- Rust repository. Runs once, on an empty data volume. Flyway creates the
-- tables when user and board start. Local development passwords only.
-- Credentials must match the APP__DATABASE__URL values in deploy/compose/dev.yml
-- and deploy/minikube/env.sample.
CREATE ROLE "user" LOGIN PASSWORD 'user';
CREATE DATABASE "user" OWNER "user";
CREATE ROLE board LOGIN PASSWORD 'board';
CREATE DATABASE board OWNER board;
