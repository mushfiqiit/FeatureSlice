# FeatureSlice — Project Specification

## Objective

FeatureSlice is a research prototype that takes a **natural-language feature description** and
extracts, from an existing software repository, an **independently executable subsystem** that
implements that feature.

The first and, for now, only supported target is **HotCRP**
(<https://github.com/kohler/hotcrp>), a PHP conference-review application. It is pinned to one
commit (see `src/main/resources/featureslice/hotcrp/target.json`).

### Intended methodology

1. **Indexing and code retrieval.** Index the target with Glean and retrieve the code relevant to
   the feature description.
2. **LLM-guided reasoning.** Use a language model to interpret the description, choose entry
   points, and decide which dependencies belong to the feature.
3. **Dependency discovery.** Compute the feature's dependency closure from static references,
   autoloader resolution and runtime traces.
4. **Extraction.** Copy the original implementation files into a standalone subsystem directory.
5. **Iterative validation.** Execute the subsystem. Diagnose failures such as missing classes,
   functions or configuration, and repeat retrieval, discovery and extraction until it runs.
6. **Differential testing.** Run the same inputs through the original checkout and the extracted
   subsystem and compare the observable behavior.
7. **Subsystem minimization.** Remove files, and later finer-grained elements, that the
   differential tests show are unnecessary.

### Implementation platform

- FeatureSlice is a Java 21 application built with Maven. It uses Picocli for the CLI, Jackson for
  JSON, and JUnit 5 for tests, and it is packaged as an executable JAR.
- All core implementation and orchestration is in Java, in the packages `featureslice.cli`,
  `indexing`, `retrieval`, `specification`, `dependency`, `extraction`, `validation`,
  `minimization`, `llm`, `model` and `hotcrp`.
- Java may invoke external tools when necessary: `php` to run target code, `git` to obtain and
  verify checkouts, and later Glean and LLM APIs. Small PHP driver scripts are allowed only as
  execution adapters, because the target feature is PHP. They call original code and never
  reimplement it.

## Permanent constraints

These constraints apply to every milestone and override convenience.

1. **Preserve original feature implementations rather than rewriting them.**
   Extracted subsystems contain the original source code. FeatureSlice may add clearly separated
   glue, such as drivers, bootstrap shims and configuration stubs, that is recorded as generated.
   It must not reimplement or "simplify" the feature's logic.

2. **Initially use file-level extraction.**
   The unit of extraction is a whole original file, copied verbatim. Finer-grained extraction
   (class or function level) is out of scope until explicitly adopted in a later milestone.

3. **Never modify the original HotCRP checkout.**
   The checkout under `upstream/hotcrp` is read-only for FeatureSlice. Nothing is written inside
   it: no edits, no generated files, no caches, no configuration files. All outputs go to
   `workspace/`. FeatureSlice verifies this: before and after a run, the checkout must be at the
   pinned commit with an empty `git status --porcelain --ignored`. The only sanctioned exception is
   `featureslice hotcrp fetch`. It may create a missing checkout, or, with `--sync` and only if the
   checkout is pristine, move it to the pinned commit.

4. **Never fabricate missing dependencies or hardcode feature outputs.**
   If the subsystem needs a class, function, file or configuration value, it must come from the
   original repository. FeatureSlice must not invent stand-ins that pretend to be original code.
   Expected outputs used for validation must come from executing the original code. They are
   never hand-written or hardcoded into drivers, tests or the subsystem.

5. **The extracted subsystem must ultimately execute independently.**
   The final subsystem runs without the original checkout: no include paths, autoload roots or
   data reads pointing into `upstream/`. It still needs a PHP interpreter with the required
   extensions. Intermediate milestones may depend on the checkout, but this is the end goal and
   is verified explicitly.

6. **Record provenance for extracted code and generated artifacts.**
   Every artifact bundle carries a `provenance.json` that records the following:
   - the target repository and commit;
   - the original path and content hash of every extracted file;
   - the generator and inputs of every generated or recorded artifact;
   - the environment it ran in (PHP and Java versions, OS).
   Artifacts without provenance are not valid results.

## Working conventions

- `docs/implementation_status.md` records completed work, architectural decisions, verification
  results and unresolved issues. It is updated at the end of every milestone.
- `docs/hotcrp_investigation.md` records findings about the target repository.
- Each milestone implements only its own scope.
