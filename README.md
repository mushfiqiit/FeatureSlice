# FeatureSlice

Research prototype that extracts an independently executable subsystem implementing a
natural-language feature description from an existing repository. The first target is
[HotCRP](https://github.com/kohler/hotcrp).

- Specification and permanent constraints: [docs/project_specification.md](docs/project_specification.md)
- Status, decisions, verification, open issues: [docs/implementation_status.md](docs/implementation_status.md)
- HotCRP findings: [docs/hotcrp_investigation.md](docs/hotcrp_investigation.md)

## Requirements

- JDK 21+ and Maven 3.6.3+
- PHP 8.1+ with ctype, json, mbstring, intl, mysqli (`featureslice env` checks)
- git

## Build and verify

```sh
export JAVA_HOME=$(/usr/libexec/java_home -v 21)   # macOS; any JDK 21+ works
mvn verify            # unit tests + integration tests against PHP and upstream/hotcrp
mvn verify -DskipITs  # unit tests only
```

## Usage

```sh
alias featureslice='java -jar target/featureslice-0.1.0-SNAPSHOT.jar'

featureslice hotcrp fetch              # clone HotCRP at the pinned commit into upstream/hotcrp
featureslice env                       # check the PHP environment
featureslice hotcrp verify             # checkout at pinned commit and unmodified?
featureslice hotcrp inspect            # static inventory (autoloader, bootstrap, components, tests)
featureslice hotcrp demo csv_parser    # run the CSV demo on the original; baseline + provenance in workspace/
```

`upstream/` (original checkouts) and `workspace/` (generated artifacts) are not committed.
