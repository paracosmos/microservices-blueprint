-- The service now trims and lowercases emails before it stores or looks them
-- up. Bring older rows in line, except where two rows would become equal:
-- those stay as they are and need an operator to merge or remove one.
UPDATE users u
   SET email = lower(trim(u.email))
 WHERE u.email <> lower(trim(u.email))
   AND NOT EXISTS (
       SELECT 1 FROM users o
        WHERE o.user_id <> u.user_id
          AND lower(trim(o.email)) = lower(trim(u.email))
   );
