# Changelog

All notable changes to Outcome will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.2.0] - Unreleased

### Changed (breaking)

- `AsyncOutcome.recoverWith` is renamed to `recoverWithAsync` (the function returns an
  `AsyncOutcome`). The new `recoverWith` takes a function returning an `Outcome`, the same
  split as `flatMap` / `flatMapAsync`.
- `Outcome.fold` returns the value itself instead of an `Outcome`, and an exception thrown by
  either function propagates to the caller. It takes plain `Function`s, so a lambda that throws
  a checked exception no longer compiles there. `AsyncOutcome.fold` still returns an
  `AsyncOutcome` and captures exceptions.
- `CheckedFunction`, `CheckedConsumer`, `CheckedSupplier` and `CheckedPredicate` extend their
  `java.util.function` counterparts, and their abstract methods are renamed to `applyChecked`,
  `acceptChecked`, `getChecked` and `testChecked`. Lambdas are not affected; classes that
  implement these interfaces are. The inherited `apply`, `accept`, `get` and `test` rethrow a
  checked exception without declaring it.
- `peekCause` and `tap` on a failure: when the action throws, the result holds both causes,
  `Cause.all(original, thrown)`. The original cause used to be lost.
- `AsyncOutcome.zip`, `sequence` and `traverse` complete as soon as any input fails instead of
  waiting for all of them. With several failures the first to arrive wins; among inputs that
  had already failed at the call, the leftmost. The other inputs keep running.
- `AsyncOutcome.toCompletableFuture()` returns an independent copy. Completing or cancelling it
  no longer affects the `AsyncOutcome`.
- `Cause.of(Throwable)` given a `CauseException` returns the `Cause` it carries instead of
  wrapping the exception.
- Exceptions of wrapped futures are unwrapped from `CompletionException` and
  `ExecutionException` before they become a `Cause`; the `errorMapper` of
  `AsyncOutcome.of(future, errorMapper)` receives the unwrapped exception.
- `Cause` has a new default method `Optional<Throwable> exception()`. A user record that
  implements `Cause` and has a component named `exception` of another type no longer
  compiles; rename the component.
- Trace logging of `AsyncOutcome` is removed, together with the SLF4J dependency and the
  `requires` line in the module descriptor. Vavr is the only runtime dependency.

### Added

- `Cause.exception()` — the throwable behind a cause, if there is exactly one.
- `Outcome`:
  - `causeOption()` — the cause without a cast.
  - `toValidation()` — conversion to Vavr `Validation<Cause, T>`.
  - `orElse(Outcome)` — fallback that is already available.
- `AsyncOutcome`:
  - Operations known from `Outcome`: `mapCause`, `flatMapCause`, `filter`, `recoverWith`,
    each also with an `Executor`.
  - `recoverAsync` — recovery with a function returning a `CompletableFuture`, also with an
    `Executor`.
  - `orElse(AsyncOutcome)` — fallback that is already running.
  - Factories `fromOutcome`, `fromCompletableFuture`, `narrow`.
  - `promise()` and `AsyncOutcome.Promise` — completion by hand, for callback APIs.
  - `firstSuccess(Iterable)` beside the varargs form.
  - `isDone()`.
- Migration guide: section "From CompletableFuture".
- The Java examples in the documentation are compiled by the build.

### Fixed

- `map(lambda)` and `peek(lambda)` on `Outcome` compile without a cast.
- A task rejected by an `Executor` becomes a `Failure`. If the source had already failed, the
  failure keeps both causes.
- `join()` and `join(Duration)` no longer throw after a rejected task or after somebody cancelled
  the future from `toCompletableFuture()`.
- The accumulating combinators of `AsyncOutcome` keep every cause when a task of one input was
  rejected.
- A null `Outcome` from the supplier of `supplyOutcome` becomes a `Failure` whose
  `NullPointerException` names what was null.
- `timeout` and `join(Duration)` accept very long durations instead of throwing an
  `ArithmeticException`, and do not cut a duration below one millisecond to zero.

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

[0.2.0]: https://github.com/Gilmor/outcome/releases/tag/v0.2.0
[0.1.0]: https://github.com/Gilmor/outcome/releases/tag/v0.1.0
