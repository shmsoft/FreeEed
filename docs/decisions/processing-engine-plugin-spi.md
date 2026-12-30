# Processing engine — executor SPI & pluggable schedulers

**Status:** proposed (2026-09-15). Companion to `processing-engine.md` (the engine direction);
this records the **code-boundary** decision that follows from its "one core, two schedulers" insight.

## Decision
Keep the open core **scheduler-agnostic** by defining a small **executor SPI**, and provide the
scale-out scheduler as a **separate pluggable implementation** rather than baking it into this
repository.

- **Open core (this repo):** a near-stateless **`process(item)`** and an **executor interface**
  (submit work, await results, apply backpressure, report status). The core never imports Kafka,
  MinIO, or any cluster dependency.
- **Local executor (this repo):** the default single-node implementation — a warm, pooled,
  out-of-process worker set (soffice / tesseract / libpff), parallel + crash-isolated. Ships and
  runs with open-source FreeEed, no extra infrastructure.
- **Distributed executor ("Piranha") — separate component, not in this repo:** implements the same
  SPI over the scale-out stack (Kafka Share-Groups control plane + MinIO/object-store claim-check
  data plane; Kafka Streams for dedup/families). Loaded as a plugin at runtime when present;
  absent, the engine uses the local executor.

## Why a clean SPI (not #ifdefs or a fork)
- **Dependency hygiene:** the base build stays light — no cluster libraries pulled into a laptop
  install. Kafka/MinIO live only with the distributed plugin.
- **One core, two schedulers:** the exact same `process(item)` runs under the local pool or the
  distributed executor — write/validate the core once (dedup + family integrity are the only
  parts that must be correct under parallelism; Bates/imaging are the separate production step).
- **Deployment picks the executor:** laptop/appliance → local; cloud/cluster → distributed. No
  code change in the core, just which executor is loaded.
- **Testability:** the local executor is the reference implementation the SPI is tested against.

## SPI shape (to firm up when we build it)
- `process(item) -> result` — pure-ish, no scheduler assumptions.
- `Executor`: `submit(items)`, capacity/backpressure hints (bound in-flight per worker so a 2 GB
  PST can't swamp a node), `status()` (submit + async job-status), a DLQ/max-attempts contract so
  a poison item can't stall a case.
- Dedup + family-integrity hooks that a distributed executor can partition by hash / family-id.

## As built (2026-12-30)
The seam now exists in `freeeed-processing`, package `org.freeeed.engine`. Plain Java, no new
dependency. What follows describes the code; where it differs from the sketch above, the code is
what was built.

- **`ProcessingItem`** — one document, self-describing: source file, original name, the paths
  recorded for it, custodian, an item id given when its container is listed, and the item id of
  its parent if it is an attachment. A family link is a value on the item, no longer "whichever
  message was written last".
- **`DocumentProcessor.process(item, workDir) -> ProcessingResult`** — the per-document step.
  Extracts text and metadata, hashes, makes the PDF image and the HTML preview. It reads no
  project and no settings, gives out no document id, and writes nothing to the output or the
  index. Its options come in as an immutable `ProcessingOptions`.
- **`ResultHandler`** — receives every result, one at a time, in the order the items were
  submitted. The three order-dependent steps live behind it (`OutputCollector`): the document id,
  the choice of duplicate master, and the output (zip, load file, index).
- **`ItemExecutor`** — `start`, `submit(item)`, `awaitIdle()`, `shutdown()`. `submit` may block;
  that is the backpressure. The contract every executor keeps is written on the interface: results
  in submission order on one thread, a work directory per call, clean-up after the result is
  handled.
- **`SerialExecutor`** — the default and the only executor in this repo: one document at a time on
  the submitting thread, which is what the engine did before. The pooled local executor described
  above is **not built**.
- **Selection** — `MainRunner` asks `ItemExecutors.forEngine(name)` with the processing engine
  named in the project. `Standard` is the serial executor; any other name is looked up with
  `java.util.ServiceLoader`, so an executor on the class path is found without a change here.

Not in the interface yet: status reporting and a retry / max-attempts contract.

**Regression gate.** `GoldenOutputTest` processes a fixed corpus end to end, in both staging
modes, and compares the load file, the extracted text, the zip listing, the previews and the index
requests with a recorded copy. The refactor above was made with that test passing, unchanged, after
every step. Any executor must pass it.

**Two things an executor cannot yet do freely.**
- *Imaging is not confined to the work directory.* The PDF image is written next to the source
  file, and whether imaging succeeds depends on that file's path. Moving it into the work
  directory changes which documents get an image, so it was left where it is.
- *Some recorded values are scratch paths.* A preview failure records the path it failed on, and
  the full-path field of an unpacked document is its temporary path. The serial executor keeps
  the directories the engine always used, so these are unchanged; an executor that uses other
  directories will record other paths.

**Still read from global configuration, below the per-document step.** `DocumentProcessor` itself
reads none, but three helpers it calls do, each a read-only setting: the e-mail parser reads one
project option (`EmlParser`), the command runner reads the process timeout (`OsUtil.runCommand`),
and the e-mail hash reads `EmailProperties`. None is order-dependent. They matter only to an
executor that runs the step in another process, which would have to carry them over.

## Boundary
- The **distributed executor is maintained in a separate repository** and integrated as a plugin;
  it is **out of scope for this open-source repo**. This record fixes only the *seam* (the SPI and
  the local implementation), so the core stays open and dependency-light regardless of how the
  scale-out engine is distributed.

## Relates to
`processing-engine.md` (Piranha / Kafka / MinIO direction, three-phase pipeline, Nuix scaling
learnings), and the production-engine split (Bates/imaging are a separate ordered step, not part
of the parallel executor).
