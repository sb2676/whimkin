# Architecture

Source: Whimkin Architecture and Class Design (Revision 3), with project scope from the revised proposal. This page describes planned behavior, not implemented behavior.

- `model` and `dto` describe the data. Validation and defensive copies are still to be added.
- `persistence.mongo` will own document mapping, schema, indexes, and queries. The collections are `villages`, `creatures`, and `buildings`. Java's `groveId` maps to MongoDB's `villageId`.
- `persistence.redis` separates tile occupancy, undo, and state caching behind three interfaces. MongoDB remains authoritative; Redis holds derived data only.
- `service` will enforce per-grove locking, business rules, and recovery. The CLI and optional UI will go through services, not directly to persistence.
- `app` will own resource wiring and lifecycle. The current CLI only verifies the entry point.

Planned defaults: `MONGODB_URI=mongodb://localhost:27017`, `MONGODB_DATABASE=whimkin`, `REDIS_URI=redis://localhost:6379/0`, and `CACHE_TTL_SECONDS=30`. No sockets are opened and no configuration is read by this scaffold.

The planned Redis keys are `grid:<villageId>`, `undo:<villageId>`, and `village:<villageId>:state`. The design assumes a single writer and standalone MongoDB; cascading deletes are ordered, not transactional.
