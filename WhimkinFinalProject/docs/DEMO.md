# Presentation walkthrough

Allow about 10 minutes. Start MongoDB/Redis and build the project using the [README](../README.md). Use one running editor. Commands are entered at `whimkin>`; each prompted field goes on its own line. The [automated transcript](evidence/step6/full-cli-transcript.txt) records the verified version of this workflow.

## 1. Seed and explain the database roles

Launch:

```powershell
java -cp "target/whimkin-0.1.0-SNAPSHOT.jar;target/dependency/*" whimkin.app.ManagementCli
```

Enter `seed`, `groves`, then `select` with Fern Grove's id. A fresh seed has three groves, twelve creatures, and nine houses. Repeating `seed` rejects existing ids without replacing records. For repeat demonstrations, reset only the sample groves as described in the README.

| Fern Grove object | Id |
| --- | --- |
| Grove | `000000000000000000001388` |
| Ember (FIRE) | `000000000000000000001389` |
| Ripple (WATER) | `00000000000000000000138a` |
| Moss (EARTH) | `00000000000000000000138b` |
| Zephyr (AIR, initially unassigned) | `00000000000000000000138c` |
| Fern Cottage (two residents) | `000000000000000000001393` |
| Moss Cottage (one resident) | `000000000000000000001394` |
| Willow Cottage (empty) | `000000000000000000001395` |

Enter `show`. Point out MongoDB's `villages`, `creatures`, and `buildings` collections, with Java `groveId` mapped to `villageId`. MongoDB owns saved objects and resident references. Redis derives tile ownership, one undo entry per grove, and the expiring state snapshot.

In a second terminal:

```powershell
docker compose exec -T redis redis-cli HGETALL grid:000000000000000000001388
```

Expect seven fields: creatures at `(0..3,0)` and houses at `(0..2,2)`.

## 2. Reject a collision and excess residents

At the CLI, enter these lines:

```text
house-add
Collision
0
0
assign
000000000000000000001393
00000000000000000000138c
```

The first operation rejects an occupied creature tile. The second rejects a third resident of Fern Cottage. Assigning Ember to Willow Cottage also rejects a creature that already has a house. Both operations preserve saved records and occupancy.

## 3. Edit, move, and demonstrate cache refresh

Run `show`, then inspect the state key and its default TTL:

```powershell
docker compose exec -T redis redis-cli GET village:000000000000000000001388:state
docker compose exec -T redis redis-cli TTL village:000000000000000000001388:state
```

Edit Zephyr through the CLI:

```text
creature-edit
00000000000000000000138c
Zephyr Demo
AIR
#D8D0EA
POLYGON
```

The cache key is now absent (`TTL` returns `-2`). `show` repopulates it with the edited name and a fresh TTL of up to 30 seconds. Waiting for expiry and running `show` also refreshes it. The automated test confirms the default TTL and accelerates only its test key's expiry to one second to keep the test short.

Move Zephyr to `(4,0)` using `creature-move` and its id. Redis releases `3,0` only after MongoDB confirms the move. Move Moss Cottage to `(3,2)` using `house-move`; Moss remains on its own tile `(2,0)`. `show` and `HGETALL` demonstrate those changes.

## 4. Guard and consume undo

Use `house-add` to place "Undo Cottage" at `(4,2)`. Copy the printed house id. Use `assign` with that house id and Zephyr's id, then `undo`: an occupied house cannot be undone. Use `unassign` with the same ids, then retry `undo`.

Only that house and its tile reservation disappear; Zephyr remains at `(4,0)`. A second `undo` reports no entry. Before undo, `TYPE undo:000000000000000000001388` reports `list`, `LLEN` reports one, and `LINDEX undo:000000000000000000001388 0` shows the placement JSON. After success the key is absent (`TYPE` reports `none`). A moved or removed last-placed house also rejects undo, and recovery clears that stale entry.

## 5. Show persistence after restart

Rename the grove using `rename`, then `quit`. Relaunch the same command, select Fern Grove by its unchanged id, and run `show`. The name, edited creature, moved objects, and resident references survive the new JVM.

For the database-container restart variant, quit the editor and run:

```powershell
docker compose restart mongo
docker compose up -d --wait
```

Relaunch and select the saved grove. The named MongoDB volume preserves its records. Both app restart and database-container restart have preserved evidence in [TESTING.md](TESTING.md).

## 6. Reconstruct Redis from MongoDB

While the selected grove's editor is running, delete only its derived grid key in the second terminal:

```powershell
docker compose exec -T redis redis-cli DEL grid:000000000000000000001388
```

Attempt `house-add` at free tile `(0,1)`. The missing grid rejects the write and blocks further writes. `show` still reads MongoDB, bypassing cache. Enter `recover`: the application rebuilds the exact ownership map, clears cached state and stale undo, and enables writes. Compare `HGETALL` with `show`.

Repeat key deletion after `quit`, then relaunch. Startup recovery reconstructs occupancy before editing. A wrong owner or missing single field is also detected before an object move/removal. Recovery changes Redis, never MongoDB.

## 7. Run the queries and show index evidence

With Fern Grove selected:

| Command | Prompted value / expected result |
| --- | --- |
| `search` | `Em` returns Ember (literal, case-sensitive prefix) |
| `filter` | `FIRE` returns Ember |
| `unassigned` | Zephyr Demo |
| `stats` | One creature per type; three houses, three occupied slots, three vacant slots |
| `stats-all` | Counts reported separately for each grove |
| `occupancy` | Resident counts two, one, zero and vacant capacity zero, one, two |
| `explain` | Enter `Em`, then `FIRE`; saves both execution plans |

Inspect `target/query-evidence/000000000000000000001388.json`. Show `queryPlanner.winningPlan`, `indexName`, and `executionStats`: `nReturned`, `totalKeysExamined`, and `totalDocsExamined`. The preserved plans used `villageId_1_name_1` for prefix search and `villageId_1_spiritType_1` for type filtering (with a separate name sort). No hint forces those plans.

Equivalent Mongo shell examples:

```javascript
const grove = ObjectId("000000000000000000001388");
db.creatures.find({villageId: grove, name: /^Em/}).sort({name: 1}).explain("executionStats");
db.creatures.find({villageId: grove, spiritType: "FIRE"}).sort({name: 1}).explain("executionStats");
db.creatures.aggregate([
  {$match: {villageId: grove}},
  {$group: {_id: "$spiritType", count: {$sum: 1}}}
]);
db.buildings.aggregate([
  {$match: {villageId: grove}},
  {$project: {name: 1, capacity: 1, residentCount: {$size: "$residentIds"},
    vacantCapacity: {$subtract: ["$capacity", {$size: "$residentIds"}]}}}
]);
```

Finish with `quit`. Keep the sample records for inspection. `docker compose down` stops the services and retains MongoDB's named data volume. Source/tests, architecture, query plans, full CLI transcript, and the final 58-test summary are the submission evidence; JavaFX is optional.
