# Testing plan

The skeleton has no executable feature tests. The baseline and GUI-profile Maven builds check compilation only. The README gives a CLI smoke check.

Later, use JUnit 5 for mapping, CRUD, grove lifecycle, grid reservations, houses, recovery, queries, and seeding. Use small test-local doubles for failure paths and isolated databases for integration tests. No Mockito dependency is needed.
