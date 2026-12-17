# The owner downloads or empties their `/data` from the admin

Filed 2026-12-17, as the data volume's v2 (`D_data_volume`).

- **A tar of `data-<id>`** from the project's page, and a button that empties it, so that an owner
  backs it up or starts afresh without asking the operator. `postgres-support.md`'s `Q_psql_dump`
  asks the same of the database: one design for both.
- **Who may**: the project's owner and co-admins, as with its build log and settings.
- **Today the operator does it by hand**, from a one-off container that mounts the volume, as the
  admin's chown does.
