# Changelog

All notable changes to Outcome will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.0.0] - 2026-12-29

The first stable release, and the first one on Maven Central: `cz.gil:outcome-core`. From this
version on, the public API changes incompatibly only in a new major version. Coming from JitPack,
replace the group `com.github.Gilmor.outcome` with `cz.gil` and remove the JitPack repository.

### Added

- `AsyncOutcome.toValueFuture()`: a `CompletableFuture<T>` that fails with the original
  exception, or with a `CauseException` if there is none, for callers that tell failures apart by
  its type. `toCompletionStage()` always fails with a `CauseException`.
- `Cause.toThrowable()`: the original exception, or a `CauseException` if there is none.
- `AsyncOutcome.supplyAsyncOutcome(supplier, executor)`: runs a supplier that returns
  an `AsyncOutcome` on an executor, without nesting the result.
- Benchmarks of asynchronous operations and combinators on futures that are still running.

### Changed

- The specification states the measured allocation of `AsyncOutcome` instead of the limits of 5 %
  overhead and one additional object.

## [0.2.1] - 2026-12-29

The first version of the 0.2 line that is available from JitPack. The library is the same as in 0.2.0.

### Fixed

- The JitPack build. JitPack could not build the tag of 0.2.0, use 0.2.1 instead.

## [0.2.0] - 2026-12-29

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
- `AsyncOutcome.supply`, `supplyOutcome` and `Outcome.toAsync(executor)` return a `Failure`
  when the executor rejects the task. They used to throw the `RejectedExecutionException`.
- `Cause` has a new default method `Optional<Throwable> exception()`. A user class that
  implements `Cause` and has an `exception()` method with another return type, such as a record
  with a component of that name, no longer compiles; rename it.
- Trace logging of `AsyncOutcome` is removed, together with the SLF4J dependency and the
  `requires` line in the module descriptor. Vavr is the only runtime dependency.
- `AsyncOutcome.supply` and `supplyOutcome` take an `Outcome.CheckedSupplier` instead of a
  `Supplier`, so their lambda may throw a checked exception. Lambdas and method references are
  not affected; pass a `Supplier` variable as `s::get`.
- A null returned by the function of `Outcome.traverse`, `Outcome.traverseAccumulating` or
  `AsyncOutcome.traverse` is a `Failure` of that element. It used to throw a
  `NullPointerException` to the caller.
- `AsyncOutcome.firstSuccess`, when all inputs fail, and `AsyncOutcome.traverseAccumulating` hold
  the causes in the order of the inputs. `firstSuccess` used the order of completion;
  `traverseAccumulating` put the exceptions of its function first.

- The literal calls `orElse(null)` and `firstSuccess(null)`, always an error, are ambiguous now
  and do not compile.

### Changed

- Outcomes and futures given as arguments, also in a collection or as the result of a function,
  may hold a subtype of the value type: an `AsyncOutcome<Integer>` goes where an
  `AsyncOutcome<Number>` is expected, without `narrow`. This covers `of`, `supplyOutcome`,
  `mapAsync`, `flatMapAsync`, `recoverWithAsync` and `orElse` of `AsyncOutcome`, its `firstSuccess`
  and `any`, and `zip`, `sequence`, `traverse` and their accumulating forms of both classes.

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
- A long chain of `any` or `firstSuccess`, where each call takes the result of the previous one,
  no longer hangs.
- A source future of a `CompletableFuture` subclass, such as those of `java.net.http.HttpClient`,
  is isolated: cancelling what `toCompletableFuture()` or `toCompletionStage()` returns does not
  reach it.
- `new CauseException(cause)` no longer throws when `message()` of a custom cause throws; the
  message of the exception is then the class name of the cause.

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

[1.0.0]: https://github.com/Gilmor/outcome/releases/tag/v1.0.0
[0.2.1]: https://github.com/Gilmor/outcome/releases/tag/v0.2.1
[0.2.0]: https://github.com/Gilmor/outcome/releases/tag/v0.2.0
[0.1.0]: https://github.com/Gilmor/outcome/releases/tag/v0.1.0
