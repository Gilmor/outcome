# Changelog

All notable changes to Outcome will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.1.0] - 2026-05-07

Initial public release.

### Added

- `Outcome<T>` — sealed sync result type (`Success` / `Failure`).
- `AsyncOutcome<T>` — async pipeline wrapping `CompletableFuture<Outcome<T>>`.
- `Cause`, `SimpleCause`, `ExceptionalCause`, `CompositeCause` — typed error values.
- `CauseException` — `RuntimeException` bridge for `CompletionStage` interop.
- Combinators:
  - Fail-fast: `zip`, `sequence`, `traverse`.
  - Accumulating: `zipAccumulating`, `sequenceAccumulating`, `traverseAccumulating`.
  - Race: `firstSuccess`, `any`.
- Cross-type composition: sync→async lifting, full async chaining
  (`map`, `mapAsync`, `flatMap`, `flatMapAsync`, `recover`, `timeout`).
- Vavr 1.0.1 interop (`toEither`, `Value<T>` contract).
- Java Serialization support.
- Trace logging for `AsyncOutcome` (SLF4J `provided` scope).
- Comprehensive Javadoc, step-by-step tutorial, migration guide,
  API cookbook, and JMH benchmarks.

[0.1.0]: https://github.com/Gilmor/outcome/releases/tag/v0.1.0
