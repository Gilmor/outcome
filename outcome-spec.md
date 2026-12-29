# Outcome Library — Design Specification

## Project Identity

| Key | Value |
|-----|-------|
| **Library name** | Outcome |
| **Package** | `cz.gil.outcome` |
| **Java version** | 17 (minimum runtime) |
| **Build tool** | Maven |
| **License** | Apache 2.0 |
| **Dependencies** | Vavr 1.0.1 (compile), JUnit 5 + AssertJ (test). Nothing else. |
| **Versioning** | Semantic Versioning (semver). Version 1.0.0 = full implementation of this spec. |
| **Scope** | General-purpose library for Java applications |

## Purpose

A lightweight functional library providing two monadic types — `Outcome<A>` (synchronous) and `AsyncOutcome<A>` (asynchronous) — for representing the result of operations that may succeed or fail. The error channel uses a single fixed base type `Cause` instead of a generic error type parameter. This makes composition across modules trivial (no `mapError` / `widen` needed) while still allowing precise error discrimination via sealed hierarchies of `Cause`.

The library is designed as a **Vavr extension**, not a replacement. It reuses Vavr's `Option`, `Either`, `Try`, and other types wherever possible and provides seamless interop with them.

### Motivation

Existing approaches in Java all have shortcomings:

- **`CompletableFuture<Either<E, A>>`** — works but the nesting destroys ergonomics; every `flatMap` requires manual unwrapping of two layers.
- **Vavr `Either<E, A>`** — excellent for sync, but no async counterpart. Two type parameters cause composition pain across different error types.
- **Vavr `Try<A>`** — error type is fixed to `Throwable`, not a domain-specific sealed hierarchy.
- **Pragmatica Lite** — similar idea (`Result`/`Promise`) but requires Java 25 and has no Vavr interop.
- **neverthrow (TypeScript)** — best design reference (`Result`/`ResultAsync`) but obviously not Java.

Outcome fills the gap: `Outcome<A>` is a right-biased `Either` with a fixed left type (`Cause`), and `AsyncOutcome<A>` wraps `CompletableFuture<Outcome<A>>` with a `CompletionStage<A>` view for drop-in interop with standard Java async APIs.

---

## Target Audience & Context

### Who

Java developers working on high-concurrency systems who know `CompletableFuture`, Vavr's `Either`/`Try`, and functional patterns in Java.

### Current Pain

Codebases of this kind often use an inconsistent mix of:
- `CompletableFuture<Either<E, A>>` — nested unwrapping boilerplate in every `flatMap`
- Raw `CompletableFuture<A>` with exception-based error handling — loses type safety on the error channel
- Mixed `Either` / `Try` / checked exceptions — no unified error model across modules

This inconsistency leads to accidental complexity, error-prone composition, and difficulty reasoning about failure propagation across async boundaries.

### Goal

Unify error handling into a single consistent model (`Outcome` / `AsyncOutcome`) that a project can adopt incrementally. Existing `CompletableFuture` and `Either` code interoperates via conversion methods — no big-bang rewrite required.

### Success Criteria

- New async code can use `AsyncOutcome` instead of raw `CompletableFuture<Either<...>>`.
- Existing modules can adopt `Outcome` incrementally via interop (no forced migration).
- Error composition across module boundaries works without `mapError` / type widening hacks.
- Zero regressions in system throughput or latency after adoption.

---

## Performance Requirements

The library is meant for systems that run hundreds of threads concurrently. `Outcome` / `AsyncOutcome` must not introduce meaningful overhead.

| Requirement | Target |
|-------------|--------|
| `Outcome` (sync path) | **Zero allocation overhead** beyond the `Success`/`Failure` record itself. No wrapping, no defensive copies. `map`/`flatMap` on `Failure` must short-circuit without invoking the function. |
| `AsyncOutcome` vs raw `CompletableFuture` | Allocation within the overhead table below. No thread hops beyond what `CompletableFuture` itself does. |
| `CompositeCause` | Lazy `message()` construction — don't concatenate cause messages until `message()` is actually called. |
| Combinators (`zip`, `sequence`) | Driven by the completion of the inputs — no polling, no busy-wait. The fail-fast async variants complete with the first failure, the accumulating ones wait for all inputs. |
| GC pressure | Records are short-lived value objects — friendly to generational GC. No finalization, no `Cleaner`. |

**Benchmark requirement:** Before 1.0.0 release, run JMH benchmarks comparing:
1. `AsyncOutcome.map/flatMap` chain vs equivalent `CompletableFuture.thenApply/thenCompose` chain
2. `Outcome.map/flatMap` chain vs equivalent `Either.map/flatMap` chain
3. `zip` of 2 and `sequence` of 10, 100 and 1000 elements

**Overhead.** The synchronous `Outcome` allocates the same as `Either` (160 B for the benchmarked chain). On success `AsyncOutcome` costs more than a raw `CompletableFuture`: every stage also carries an `Outcome`. Measured with version 0.2.1 on futures that are still running when the steps are attached (JMH, Java 17, a 4-vCPU virtual machine on Intel Core Ultra 7 255U, median time):

| Operation | `CompletableFuture` | `AsyncOutcome` |
|-----------|---------------------|----------------|
| `of` + `map` | 43 ns, 88 B | 78 ns, 216 B |
| `map` + `flatMapAsync` + `recover`, success | 112 ns, 216 B | 157 ns, 448 B |
| the same chain, failure | 1086 ns, 1040 B | 161 ns, 448 B |
| `zip` of 2 (`thenCombine`) | 91 ns, 176 B | 590 ns, 1376 B |
| `sequence` of 10 (`allOf`) | 0.7 µs, 1592 B | 6 µs, 5920 B |
| `sequence` of 100 (`allOf`) | 8.6 µs, 14 072 B | 26 µs, 57 568 B |
| `sequence` of 1000 (`allOf`) | 139 µs, 139 298 B | 271 µs, 576 500 B |

The times are indicative only: on a loaded machine they were up to 3.5 times higher, and those of `sequence` of 1000 differed almost 3 times even between forks of one quiet run. `zip` and `sequence` do more than their counterparts: they complete with the first failure. They are built from JDK stages on purpose, so that long chains of combinators do not overflow the stack.

**Requirement:** a release must not allocate over 10 % more bytes per operation than the `AsyncOutcome` column of this table (`-prof gc`, median `gc.alloc.rate.norm`, Java 17, 3 forks of 5 iterations). Allocation is compared because it hardly depends on the load of the machine. A release that has to exceed it updates the table and says why in the changelog.

---

## Documentation Requirements

### Javadoc

Every public type and method must have Javadoc with:
- One-line summary
- `@param` / `@return` / `@throws` as applicable
- **Code example** in `{@code ...}` or `<pre>` block for every method — showing input, operation, and expected result

### Markdown documentation

| Document | Content |
|----------|---------|
| `README.md` | Quick start, Maven coordinates, 3-minute overview with code |
| `docs/guide.md` | Comprehensive guide: Outcome basics, AsyncOutcome, error modeling with Cause, Vavr interop, CompletionStage interop |
| `docs/migration.md` | Migration patterns: `CompletableFuture<Either<E,A>>` → `AsyncOutcome`, `Try` → `Outcome`, raw exception-based CF → `AsyncOutcome` |
| `docs/examples.md` | End-to-end examples: HTTP handler, DB operation, validation pipeline, async fan-out/fan-in, timeout + retry |
| `docs/api-cookbook.md` | Quick-reference: one example per method, organized by type (`Cause`, `Outcome`, `AsyncOutcome`) |

### Examples scope

Each API method must have at least one example in `docs/api-cookbook.md` demonstrating:
- Basic usage (success path)
- Failure path behavior
- Edge cases where relevant (null, exception in function, timeout)

Additionally, `docs/examples.md` must include combination examples showing realistic multi-step chains mixing sync and async operations, error recovery, and accumulating validation.

---

## Core Types

### `Cause` — The Error Base Type

```
cz.gil.outcome.Cause
```

An interface (not sealed at library level) that all error types implement. The library provides a few built-in implementations, but users are expected to define their own sealed hierarchies.

**Requirements:**

- `Cause` is an interface extending `Serializable`, with `String message()` as the only abstract method. The default method `Optional<Throwable> exception()` returns empty; `ExceptionalCause` returns its throwable.

- **Identity contract:** `Cause` implementations MUST provide meaningful `equals()` and `hashCode()`. `SimpleCause` and `ExceptionalCause` are records (automatic), `CompositeCause` is a final class that compares its causes. User-defined implementations SHOULD use records within sealed hierarchies — document this as a strong recommendation.

- **`toString()` convention:** `SimpleCause` and `ExceptionalCause` use the format of records, e.g. `SimpleCause[message=Payment failed]`. `CompositeCause` lists its causes: `CompositeCause(<cause>, <cause>)`. User-defined record causes get the record format for free.

- **Built-in implementations:**
  - `Cause.of(String message)` — simple text cause
  - `Cause.of(Throwable t)` — wraps an exception; a `CauseException` returns the `Cause` it carries
  - `Cause.of(String message, Throwable t)` — both
  - `Cause.all(Iterable<? extends Cause> causes)` — creates a `CompositeCause` (see below)
  - `Cause.all(Cause first, Cause... rest)` — varargs convenience

- **`CompositeCause`** — a built-in `Cause` implementation that holds multiple causes:
  ```java
  final class CompositeCause implements Cause {
      // message() returns all cause messages joined by "; "
      // exception() returns Optional.empty() (individual causes carry their own exceptions)
      // Provides: Seq<Cause> causes(), <C extends Cause> Seq<C> filter(Class<C> type)
  }
  ```
  `CompositeCause` is used by accumulating combinators (see Error Accumulation section). It flattens nested `CompositeCause` — `Cause.all(composite1, composite2)` produces a single flat list. An empty list of causes is not allowed (throws `IllegalArgumentException`). A single-element list unwraps to the sole cause (no wrapping in `CompositeCause`).

- Users define domain causes as:
  ```java
  sealed interface PaymentError extends Cause {
      record Declined(String code, String reason) implements PaymentError { ... }
      record Timeout(Duration elapsed) implements PaymentError { ... }
  }
  ```

- `Cause` must NOT extend `Throwable` — it is a value, not an exception. However, provide `Cause.toException()` for interop when needed (returns a `CauseException extends RuntimeException` wrapping the Cause), and `Cause.toThrowable()`, which returns the original exception if there is one and `toException()` otherwise.

### `Outcome<A>` — Synchronous Result

```
cz.gil.outcome.Outcome<A>
```

A right-biased monadic container that holds either a success value of type `A` or a `Cause`. Conceptually equivalent to `Either<Cause, A>` with an opinionated API.

**Type hierarchy:**

```java
public sealed interface Outcome<A> extends io.vavr.Value<A>, Serializable 
    permits Outcome.Success, Outcome.Failure {
    
    record Success<A>(A value) implements Outcome<A> { }
    record Failure<A>(Cause cause) implements Outcome<A> { }
}
```

**Requirements:**

1. **Implements `io.vavr.Value<A>`** — this brings `map`, `get`, `getOrElse`, `getOrElseThrow`, `toJavaOptional`, `toOption`, `toEither`, `toTry`, `iterator`, `isEmpty`, `isSingleValued` (returns true), `isAsync` (returns false), `isLazy` (returns false) and all other Value contract methods.

2. **Factory methods:**
   - `Outcome.success(A value)` — creates a Success
   - `Outcome.failure(Cause cause)` — creates a Failure
   - `Outcome.of(CheckedSupplier<A> supplier)` — executes supplier, catches exceptions and wraps them as `Cause`
   - `Outcome.fromEither(Either<? extends Cause, ? extends A> either)` — converts from Vavr Either
   - `Outcome.fromTry(Try<? extends A> tryValue)` — converts from Vavr Try (Throwable → Cause)
   - `Outcome.fromOption(Option<? extends A> option, Supplier<? extends Cause> causeSupplier)` — converts from Vavr Option
   - `Outcome.narrow(Outcome<? extends A> outcome)` — covariant narrowing helper

3. **Core operations (beyond Value contract):**

   User functions are taken as `CheckedFunction`, `CheckedConsumer`, `CheckedSupplier` and `CheckedPredicate`, nested in `Outcome`. They extend the `java.util.function` interfaces of the same kind and allow checked exceptions; the abstract methods are `applyChecked`, `acceptChecked`, `getChecked` and `testChecked`. The lists below, also those of `AsyncOutcome`, write the plain names and leave out the wildcards for brevity: a function may take a supertype and return a subtype, and outcomes and futures given as arguments may hold a subtype. Plain JDK interfaces are taken by `Outcome.fold`, by the cause suppliers of `filter` and `fromOption`, and by the error mapper of `AsyncOutcome.of`. A variable of a JDK type is passed to the other operations as a method reference (`f::apply`, `s::get`); `Outcome.map` and `Outcome.peek` take both.

   - `<B> Outcome<B> map(Function<A, B> f)` — map over success value
   - `<B> Outcome<B> flatMap(Function<A, Outcome<B>> f)` — monadic bind
   - `Outcome<A> mapCause(Function<Cause, Cause> f)` — transform the error
   - `Outcome<A> flatMapCause(Function<Cause, Outcome<A>> f)` — monadic bind on the failure side; on Success returns the success unchanged
   - `Outcome<A> peek(Consumer<A> action)` — side effect on success
   - `Outcome<A> peekCause(Consumer<Cause> action)` — side effect on failure; if the action throws, the result holds both causes, `Cause.all(original, thrown)`
   - `Outcome<A> tap(Consumer<A> onSuccess, Consumer<Cause> onFailure)` — side effect on either side (useful for logging/tracing); a throwing action behaves as in `peek` and `peekCause`
   - `<B> B fold(Function<Cause, B> onFailure, Function<A, B> onSuccess)` — catamorphism; returns the value itself, and an exception from either function propagates to the caller
   - `Outcome<A> recover(Function<Cause, A> f)` — recover from failure to success
   - `Outcome<A> recoverWith(Function<Cause, Outcome<A>> f)` — recover with another Outcome
   - `Outcome<A> filter(Predicate<A> p, Supplier<Cause> causeIfFalse)` — filter with cause on mismatch
   - `Outcome<A> orElse(Outcome<A> other)` — fallback
   - `Outcome<A> orElse(Supplier<Outcome<A>> other)` — lazy fallback
   - `boolean isSuccess()`
   - `boolean isFailure()`
   - `Option<Cause> causeOption()` — Failure → Some, Success → None
   - `Option<A> toOption()` — Success → Some, Failure → None
   - `Either<Cause, A> toEither()` — direct conversion
   - `Try<A> toTry()` — Cause → Throwable via `Cause.toException()`
   - `Validation<Cause, A> toValidation()` — Success → Valid, Failure → Invalid
   - `AsyncOutcome<A> toAsync()` — lift to async (already completed)
   - `AsyncOutcome<A> toAsync(Executor executor)` — lift with explicit executor

   Fatal errors (`OutOfMemoryError` and the like) are not captured; the synchronous API rethrows them.

4. **Static combinators:**
   - `Outcome<Tuple2<A, B>> zip(Outcome<A> a, Outcome<B> b)` — combine two outcomes (fail-fast: returns first failure)
   - `Outcome<Tuple3<A, B, C>> zip(Outcome<A> a, Outcome<B> b, Outcome<C> c)` — combine three
   - ... up to `zip` with 8 parameters returning `Tuple8` (mirrors Vavr Tuple arity)
   - `Outcome<Seq<A>> sequence(Iterable<Outcome<A>> outcomes)` — all-or-nothing (fail-fast)
   - `Outcome<Seq<A>> traverse(Iterable<B> items, Function<B, Outcome<A>> f)` — map + sequence (fail-fast); a function that throws or returns null is the failure of that element

### `AsyncOutcome<A>` — Asynchronous Result

```
cz.gil.outcome.AsyncOutcome<A>
```

An asynchronous container wrapping `CompletableFuture<Outcome<A>>`. Provides the same operations as `Outcome` but in an async context.

**Requirements:**

1. **Does NOT implement `CompletionStage<A>` directly.** Instead, provides a `CompletionStage<A>` view via `toCompletionStage()` (see CompletionStage Interop section below). This avoids the semantic conflict between Outcome's "failure is a value" and CompletionStage's "failure is an exception".

2. **Exception capture policy:** Any user-supplied function (`map`, `flatMap`, `recover`, etc.) that throws an exception during async execution is automatically caught and converted to `Cause.of(throwable)`, resulting in a `Failure`. This matches the principle that domain code should never cause the underlying `CompletableFuture` to complete exceptionally — exceptions are captured into `Outcome.Failure`. The same holds for a failed or cancelled source future, a task rejected by an executor and a null where an outcome or a future was expected. Fatal errors are captured too, because there is no caller to rethrow them to.

3. **Executor model — mirrors `CompletableFuture`:** Every async operation that accepts a user function comes in two variants:
   - **Without executor:** Runs on the completing thread (same as `CF.thenApply`)
   - **With `Executor` parameter:** Runs on the given executor (same as `CF.thenApplyAsync(fn, executor)`)

   There are NO variants using the default `ForkJoinPool.commonPool()` without explicit executor. If the user wants `ForkJoinPool`, they pass it explicitly. This avoids hidden thread-pool usage.

4. **Factory methods:**
   - `AsyncOutcome.success(A value)` — already resolved success
   - `AsyncOutcome.failure(Cause cause)` — already resolved failure
   - `AsyncOutcome.of(CompletableFuture<A> future)` — wraps a CF; if the CF completes exceptionally, captures as Cause, unwrapped from `CompletionException` and `ExecutionException`
   - `AsyncOutcome.of(CompletableFuture<A> future, Function<Throwable, Cause> errorMapper)` — wraps with explicit error mapping
   - `AsyncOutcome.fromOutcome(Outcome<A> outcome)` — lift sync to async
   - `AsyncOutcome.fromCompletableFuture(CompletableFuture<Outcome<A>> future)` — wraps directly
   - `AsyncOutcome.supply(CheckedSupplier<A> supplier, Executor executor)` — runs supplier on given executor, catches exceptions, checked ones included, as Cause
   - `AsyncOutcome.supplyOutcome(CheckedSupplier<Outcome<A>> supplier, Executor executor)` — runs supplier that returns Outcome on given executor, catches exceptions in the same way
   - `AsyncOutcome.supplyAsyncOutcome(CheckedSupplier<AsyncOutcome<A>> supplier, Executor executor)` — runs supplier that returns AsyncOutcome on given executor without nesting, catches exceptions in the same way
   - `AsyncOutcome.narrow(AsyncOutcome<? extends A> outcome)` — covariant narrowing helper
   - `AsyncOutcome.promise()` — returns a `Promise<A>` completed by hand: `succeed(value)`, `fail(cause)`, `outcome()`; the first completion wins

5. **Core operations (mirroring Outcome but async):**

   Each operation listed below that takes a user function has an overload with trailing `Executor executor` parameter (not listed for brevity). E.g. `map(Function<A, B> f)` + `map(Function<A, B> f, Executor executor)`.

   - `<B> AsyncOutcome<B> map(Function<A, B> f)` — map over success, function is sync
   - `<B> AsyncOutcome<B> mapAsync(Function<A, CompletableFuture<B>> f)` — map with async function; if returned CF completes exceptionally, captured as Cause
   - `<B> AsyncOutcome<B> flatMap(Function<A, Outcome<B>> f)` — bind with sync Outcome-returning function
   - `<B> AsyncOutcome<B> flatMapAsync(Function<A, AsyncOutcome<B>> f)` — bind with async function
   - `AsyncOutcome<A> mapCause(Function<Cause, Cause> f)` — transform the error
   - `AsyncOutcome<A> flatMapCause(Function<Cause, Outcome<A>> f)` — monadic bind on failure side
   - `AsyncOutcome<A> peek(Consumer<A> action)` — side effect on success
   - `AsyncOutcome<A> peekCause(Consumer<Cause> action)` — side effect on failure; a throwing action keeps both causes as in `Outcome`
   - `AsyncOutcome<A> tap(Consumer<A> onSuccess, Consumer<Cause> onFailure)` — side effect on either side
   - `<B> AsyncOutcome<B> fold(Function<Cause, B> onFailure, Function<A, B> onSuccess)` — fold returns an `AsyncOutcome` because the inner Outcome hasn't resolved yet; exceptions are captured
   - `AsyncOutcome<A> recover(Function<Cause, A> f)` — sync recovery
   - `AsyncOutcome<A> recoverAsync(Function<Cause, CompletableFuture<A>> f)` — async recovery
   - `AsyncOutcome<A> recoverWith(Function<Cause, Outcome<A>> f)` — recover with Outcome
   - `AsyncOutcome<A> recoverWithAsync(Function<Cause, AsyncOutcome<A>> f)` — recover with AsyncOutcome
   - `AsyncOutcome<A> filter(Predicate<A> p, Supplier<Cause> causeIfFalse)` — filter
   - `AsyncOutcome<A> orElse(AsyncOutcome<A> other)` — fallback
   - `AsyncOutcome<A> orElse(Supplier<AsyncOutcome<A>> other)` — lazy fallback
   - `AsyncOutcome<A> timeout(Duration duration, Cause timeoutCause)` — fail with given cause if not completed within duration. Does NOT cancel the underlying computation — only completes the AsyncOutcome with the timeout Cause, on the delay-scheduler thread of the JDK.
   - `boolean isDone()` — whether the result is available
   - `Outcome<A> join()` — blocking unwrap (like `CompletableFuture.join()` but returns `Outcome`, never throws)
   - `Outcome<A> join(Duration timeout)` — blocking unwrap with timeout; returns a `Failure` with the message `Timeout after <timeout>` on timeout; a zero or negative timeout does not wait
   - `CompletableFuture<Outcome<A>> toCompletableFuture()` — returns an independent copy of the underlying CF<Outcome>; completing or cancelling it does not affect the AsyncOutcome
   - `CompletionStage<A> toCompletionStage()` — returns a `CompletionStage<A>` view where `Success(a)` completes normally with `a` and `Failure(cause)` completes exceptionally with `CauseException` (see CompletionStage Interop section)
   - `CompletableFuture<A> toValueFuture()` — like `toCompletionStage()`, but `Failure(cause)` completes exceptionally with `cause.toThrowable()`, the original exception if there is one

6. **Static combinators:**
   - `AsyncOutcome<Tuple2<A, B>> zip(AsyncOutcome<A> a, AsyncOutcome<B> b)` — parallel combination (fail-fast: completes with the first failure without waiting for the rest; the other inputs keep running)
   - ... up to `zip` with 8 parameters returning `Tuple8` (mirrors Vavr Tuple arity)
   - `AsyncOutcome<Seq<A>> sequence(Iterable<AsyncOutcome<A>> outcomes)` — all-or-first-failure, fail-fast like `zip`
   - `AsyncOutcome<Seq<A>> traverse(Iterable<B> items, Function<B, AsyncOutcome<A>> f)` — map + sequence; a function that throws or returns null is the failure of that element, and the later elements are not started
   - `AsyncOutcome<A> firstSuccess(Iterable<AsyncOutcome<A>> outcomes)` and `firstSuccess(AsyncOutcome<A>... outcomes)` — first to succeed wins; if all fail, the causes are accumulated in the order of the inputs
   - `AsyncOutcome<A> any(AsyncOutcome<A>... outcomes)` — first to complete (success or failure); among inputs already completed at the call, the leftmost

7. **Cancellation is not propagated** to a source future — not by a timeout, a fail-fast combinator or a cancelled copy from `toCompletableFuture()`. This holds also for a subclass of `CompletableFuture` whose derived stages may cancel it, such as the futures of `java.net.http.HttpClient`.

---

## Cross-Type Composition

This is the critical ergonomic feature. Operations that cross sync/async boundaries must work naturally:

```java
// Outcome → AsyncOutcome lifting (explicit)
Outcome<User> user = findUser(id);
AsyncOutcome<Account> account = user.toAsync()
    .flatMapAsync(u -> loadAccountAsync(u.id()));

// flatMap on Outcome accepting AsyncOutcome-returning function
// This is intentionally NOT on Outcome itself — the caller explicitly lifts.
// Keeps Outcome purely synchronous.

// AsyncOutcome accepting sync Outcome-returning functions in flatMap
AsyncOutcome<Tx> result = loadDataAsync(id)
    .flatMap(data -> validateSync(data))        // sync function, returns Outcome
    .flatMapAsync(data -> authorizeAsync(data))  // async function, returns AsyncOutcome
    .flatMap(data -> enrichSync(data));           // sync again
```

---

## Vavr Interop

Seamless, zero-friction conversion between Outcome and Vavr types:

| From | To | Method |
|------|----|--------|
| `Outcome<A>` | `Either<Cause, A>` | `outcome.toEither()` |
| `Outcome<A>` | `Try<A>` | `outcome.toTry()` |
| `Outcome<A>` | `Option<A>` | `outcome.toOption()` |
| `Outcome<A>` | `Validation<Cause, A>` | `outcome.toValidation()` |
| `Either<? extends Cause, A>` | `Outcome<A>` | `Outcome.fromEither(either)` |
| `Try<A>` | `Outcome<A>` | `Outcome.fromTry(tryVal)` |
| `Option<A>` | `Outcome<A>` | `Outcome.fromOption(opt, causeSupplier)` |
| `AsyncOutcome<A>` | `CompletableFuture<Outcome<A>>` | `asyncOutcome.toCompletableFuture()` |
| `AsyncOutcome<A>` | `CompletionStage<A>` | `asyncOutcome.toCompletionStage()` |
| `AsyncOutcome<A>` | `CompletableFuture<A>`, original exceptions | `asyncOutcome.toValueFuture()` |
| `CompletableFuture<A>` | `AsyncOutcome<A>` | `AsyncOutcome.of(cf)` |
| `CompletableFuture<Outcome<A>>` | `AsyncOutcome<A>` | `AsyncOutcome.fromCompletableFuture(cf)` |
| `Outcome<A>` | `AsyncOutcome<A>` | `outcome.toAsync()` |
| `AsyncOutcome<A>` | `Outcome<A>` | `asyncOutcome.join()` (blocking) |

Because `Outcome<A>` implements `Value<A>`, all Vavr operations defined on `Value` are available — including `toJavaList()`, `toJavaMap()`, `toJavaOptional()`, `toJavaStream()`, etc.

---

## CompletionStage Interop

`AsyncOutcome<A>` does **not** implement `CompletionStage<A>` directly. The semantic mismatch is fundamental: `CompletionStage` treats failure as an exceptional completion, while `AsyncOutcome` treats failure as a normal value (`Outcome.Failure`). Implementing the interface directly would create ambiguity — when does `Failure` become an exception?

Instead, `AsyncOutcome` provides a **view method**:

```java
CompletionStage<A> stage = asyncOutcome.toCompletionStage();
```

**Translation rules:**
- `Outcome.Success(a)` → stage completes normally with value `a`
- `Outcome.Failure(cause)` → stage completes exceptionally with `CauseException(cause)`

**Reverse direction:**
```java
AsyncOutcome<A> outcome = AsyncOutcome.of(completableFuture);
// CF completes normally with a  → Success(a)
// CF completes exceptionally    → Failure(Cause.of(throwable)), a carried Cause is restored
```

This design means:
- Outcome-native code uses `map`/`flatMap`/`recover` — domain failures are values, never exceptions.
- Standard Java interop (passing to APIs expecting `CompletionStage`) uses `toCompletionStage()` — explicit, no surprise.
- Incoming `CompletableFuture` from external APIs is wrapped via `AsyncOutcome.of(cf)` — exceptions are captured into `Cause`.

**`CauseException` recovery:** When consuming a `CompletionStage` that was created from an `AsyncOutcome`, the receiver can recover the original `Cause`:

```java
stage.exceptionally(ex -> {
    if (ex.getCause() instanceof CauseException ce) {
        Cause original = ce.cause();  // recover the typed Cause
    }
    return fallback;
});
```

---

## Error Accumulation

Standard `flatMap` chains are fail-fast — the first failure short-circuits the rest. For validation scenarios where you want to collect **all** errors, the library provides accumulating combinators. These use `CompositeCause` to aggregate multiple failures.

### Accumulating combinators on `Outcome`

```java
// Validate all, collect all failures into CompositeCause
Outcome<Tuple2<A, B>> zipAccumulating(Outcome<A> a, Outcome<B> b)
Outcome<Tuple3<A, B, C>> zipAccumulating(Outcome<A> a, Outcome<B> b, Outcome<C> c)
// ... up to 8 parameters (mirrors zip arity)

Outcome<Seq<A>> sequenceAccumulating(Iterable<Outcome<A>> outcomes)
Outcome<Seq<B>> traverseAccumulating(Iterable<A> items, Function<A, Outcome<B>> f)
```

**Semantics:**
- If all outcomes are `Success`, returns `Success` with combined values.
- If several are `Failure`, returns `Failure` with `CompositeCause` containing all failure causes (flattened), in the order of the inputs. A single failure keeps its cause as it is.
- An element of `traverseAccumulating` whose function throws or returns null counts as a failure of that element.
- Unlike fail-fast `zip`/`sequence`, all outcomes are always evaluated.

### Example: Form validation

```java
Outcome<String> name = validateName(input.name());       // Failure(NameTooShort(...))
Outcome<Email> email = validateEmail(input.email());     // Failure(InvalidEmail(...))
Outcome<Integer> age = validateAge(input.age());         // Success(25)

Outcome<Tuple3<String, Email, Integer>> result =
    Outcome.zipAccumulating(name, email, age);
// → Failure(CompositeCause([NameTooShort(...), InvalidEmail(...)]))

// Recovering individual causes:
result.peekCause(cause -> {
    if (cause instanceof CompositeCause cc) {
        Seq<NameError> nameErrors = cc.filter(NameError.class);
        Seq<EmailError> emailErrors = cc.filter(EmailError.class);
    }
});
```

### Accumulating combinators on `AsyncOutcome`

Mirror the sync versions but run all evaluations in parallel:

```java
AsyncOutcome<Tuple2<A, B>> zipAccumulating(AsyncOutcome<A> a, AsyncOutcome<B> b)
// ... up to 8 parameters
AsyncOutcome<Seq<A>> sequenceAccumulating(Iterable<AsyncOutcome<A>> outcomes)
AsyncOutcome<Seq<B>> traverseAccumulating(Iterable<A> items, Function<A, AsyncOutcome<B>> f)
```

All async outcomes are started immediately (parallel). Results are collected once all complete. Several failures are accumulated into `CompositeCause` in the order of the inputs, not of their completion.

---

## Pattern Matching

`Outcome` is a sealed interface with record implementations, making it a natural fit for Java pattern matching (enhanced `instanceof` in Java 17, record patterns and pattern matching in `switch` in Java 21+).

### Basic pattern matching (Java 17)

```java
Outcome<User> result = findUser(id);

if (result instanceof Outcome.Success<User> success) {
    System.out.println("Found: " + success.value().name());
} else if (result instanceof Outcome.Failure<User> failure) {
    System.out.println("Error: " + failure.cause().message());
}
```

### Matching on domain Cause hierarchies (Java 21+)

```java
Outcome<Payment> result = processPayment(order);

if (result instanceof Outcome.Failure<Payment>(var cause)) {
    switch (cause) {
        case PaymentError.Declined d -> log.warn("Declined: {}", d.reason());
        case PaymentError.Timeout t  -> retry(order);
        case CompositeCause cc       -> cc.causes().forEach(c -> log.error("{}", c));
        default                      -> log.error("Unexpected: {}", cause);
    }
}
```

### Using fold (functional alternative to pattern matching)

```java
String message = result.fold(
    cause -> "Error: " + cause.message(),
    user  -> "Hello, " + user.name()
);
```

---

## Project Structure

```
outcome/
├── pom.xml                             # Parent POM
├── docs/                               # Guide, tutorial, cookbook, examples, migration
├── outcome-core/                       # The library
│   ├── pom.xml
│   └── src/
│       ├── main/java/
│       │   ├── module-info.java
│       │   └── cz/gil/outcome/
│       │       ├── Cause.java              # Error base interface + SimpleCause, ExceptionalCause
│       │       ├── CauseException.java     # RuntimeException wrapper for Cause
│       │       ├── Outcome.java            # Sealed interface, Success/Failure records, Checked* interfaces
│       │       ├── AsyncOutcome.java       # Async wrapper with CompletionStage view, Promise
│       │       └── CompositeCause.java     # Built-in Cause for accumulated errors
│       └── test/
│           ├── java/cz/gil/outcome/
│           │   ├── CauseTest.java
│           │   ├── CauseExceptionTest.java
│           │   ├── CompositeCauseTest.java
│           │   ├── OutcomeTest.java
│           │   ├── OutcomeCauseAndConversionTest.java
│           │   ├── OutcomeVavrInteropTest.java
│           │   ├── OutcomeSerializationTest.java
│           │   ├── OverloadResolutionTest.java
│           │   ├── ArgumentTypesTest.java
│           │   ├── AsyncOutcomeTest.java
│           │   ├── AsyncOutcomeOperationsTest.java
│           │   ├── AsyncOutcomeNormalisationTest.java
│           │   ├── AsyncOutcomeFailFastTest.java
│           │   ├── AsyncOutcomeDeepChainTest.java
│           │   ├── AsyncOutcomeForeignFutureTest.java
│           │   ├── AsyncOutcomeBoundaryTest.java
│           │   ├── AsyncOutcomeCompletionStageTest.java
│           │   ├── AsyncOutcomeCompletionStageTckTest.java
│           │   ├── CrossTypeCompositionTest.java
│           │   ├── CombinatorTest.java
│           │   ├── AccumulatingCombinatorTest.java
│           │   └── DocExamplesTest.java    # Compiles the Java examples of README.md and docs/
│           └── resources/doc-examples/     # Declarations shared by the examples of each document
└── outcome-benchmarks/                 # JMH benchmarks
```

---

## Implementation Notes

### Null handling

Follow Vavr convention: **nulls are permitted as success values.** `Outcome.success(null)` is a valid `Success(null)`, just as Vavr's `Option.some(null)` is a valid `Some(null)`. Factory methods do NOT throw on null values. However, `Cause` arguments in `Outcome.failure(cause)` MUST be non-null (throws `NullPointerException`). Mapping functions passed to `map`, `flatMap` etc. may return null — the result of `map` is `Success(null)`. A null `Outcome`, `AsyncOutcome` or future returned by the function of an instance method such as `flatMap`, or of `traverse` and `traverseAccumulating`, becomes a `Failure` with a `NullPointerException`.

### Outcome as records

Use Java 17 sealed interface with record implementations. Records give us `equals`, `hashCode`, `toString` for free. The `Failure` record is parameterized on `<A>` even though it doesn't hold an `A` — this is necessary for the type system.

### AsyncOutcome internals

Internally, `AsyncOutcome<A>` holds a `CompletableFuture<Outcome<A>>` (not `CompletableFuture<A>`). This is critical — the inner future **never** completes exceptionally and never with null. Every error, `OutOfMemoryError` included, is represented as `Outcome.Failure` inside the resolved future. The inner future never leaves the class; `toCompletableFuture()` returns a copy.

An input that never completes keeps a small reference for each operation attached to it, also after the result of that operation is known; a combinator keeps its other inputs with it, their values included. Only `any` leaves nothing behind.

The `toCompletionStage()` view method creates a derived `CompletableFuture<A>` that translates `Outcome.Failure` to an exceptional completion with `CauseException`. This allows standard Java code expecting `CompletionStage` to see failures as exceptions, while Outcome-aware code uses the richer native API.

### Thread safety

`Outcome` is immutable and thread-safe by construction (sealed interface + records).

`AsyncOutcome` delegates all concurrency to `CompletableFuture` and adds no mutable state.

### Value<A> contract for Outcome

- `get()` — returns value on Success, throws `NoSuchElementException` on Failure (as per Value contract)
- `isEmpty()` — true for Failure, false for Success
- `isSingleValued()` — always true
- `isAsync()` — always false
- `isLazy()` — always false
- `iterator()` — single-element iterator for Success, empty for Failure
- `map()` and `flatMap()` — as described above

### Serialization

`Outcome<A>` (and its `Success`/`Failure` subtypes) **must** implement `java.io.Serializable`. This is required for distributed caches, where Outcome instances are serialized across cluster nodes. `Cause` implementations should also be `Serializable`.

`AsyncOutcome<A>` does NOT need to be `Serializable` — it represents an in-flight computation and is not meaningful to serialize.

Note: Serialization works correctly only when the contained value `A` and the `Cause` implementation are themselves `Serializable`. Document this contract but do not enforce it at compile time (same approach as `ArrayList<T>` — Serializable regardless of T).

### What NOT to implement

- Do NOT add logging or metrics. This is a pure functional library.
- Do NOT add Spring or any framework integration. Keep it zero-dependency (besides Vavr).
- Do NOT create an SPI / plugin mechanism. Keep it simple.

---

## Testing Requirements

Comprehensive test coverage for:

1. **Outcome:** all factory methods, all operations, monad laws (left identity, right identity, associativity), edge cases (null values, exceptions in mapping functions).
2. **AsyncOutcome:** all factory methods, all operations, async behavior (verify non-blocking), timeout behavior, exception propagation.
3. **CompletionStage contract:** The `CompletionStage<A>` view returned by `toCompletionStage()` must pass all standard CompletionStage behavioral expectations — chaining with `thenApply`, `thenCompose`, `thenCombine`, `whenComplete`, `exceptionally`, etc. Verify that `Outcome.Failure` correctly translates to exceptional completion with `CauseException`.
4. **Vavr interop:** round-trip conversions (Outcome → Either → Outcome, Outcome → Try → Outcome, etc.)
5. **Cross-type composition:** mixing sync/async in chains, lifting, blocking join.
6. **Combinators:** `zip`, `sequence`, `traverse`, `firstSuccess`, `any` — including partial failure scenarios. Test zip arities 2 through 8.
6b. **Accumulating combinators:** `zipAccumulating`, `sequenceAccumulating`, `traverseAccumulating` — verify all failures are collected into `CompositeCause`, test with mixed success/failure inputs, verify `CompositeCause` flattening.
6c. **CompositeCause:** construction, flattening, `filter(Class)`, single-element unwrap, empty rejection.
7. **Cause hierarchy:** test with user-defined sealed cause hierarchies, pattern matching in fold/recover.
8. **CompletionStage view behavioral parity:** Reimplement / adapt the key tests from OpenJDK's `CompletableFutureTest` (part of `jdk/test/java/util/concurrent/CompletableFuture/`) to verify that the `CompletionStage<A>` returned by `toCompletionStage()` behaves correctly. This includes: basic completion, dependent actions (`thenApply`, `thenAccept`, `thenRun`), composition (`thenCompose`, `thenCombine`, `applyToEither`, `acceptEither`), exception handling (`exceptionally`, `handle`, `whenComplete`), and cancellation. Verify that `Outcome.Failure` correctly translates to `CauseException` in all cases. The goal is NOT to copy-paste the entire JDK test suite, but to extract the behavioral contracts and verify the view honors them. Create a dedicated `AsyncOutcomeCompletionStageTckTest` class for this.
9. **Exception capture:** Verify that exceptions thrown inside `map`, `flatMap`, `recover`, and other user functions on both `Outcome` and `AsyncOutcome` are caught and converted to `Failure(Cause.of(exception))`. The underlying `CompletableFuture` must never complete exceptionally due to user function errors.
10. **Performance benchmarks:** JMH benchmarks as specified in Performance Requirements section. Run before each release and compare with the overhead table there.
11. **Serialization:** Verify that `Outcome.Success` and `Outcome.Failure` (and built-in `Cause` implementations) survive Java serialization round-trips (`ObjectOutputStream` → `ObjectInputStream`). Test with: simple types (`String`, `Integer`), complex nested types, custom `Cause` sealed hierarchies, and verify that `equals`/`hashCode` hold after deserialization. Include a negative test confirming that non-serializable value types cause `NotSerializableException` at runtime.

---

## Design Decisions Summary

| Decision | Choice | Rationale |
|----------|--------|-----------|
| Single error type parameter (`Cause`) vs. generic `E` | Fixed `Cause` | Trivial composition across modules; no `mapError`/`widen` boilerplate. Users discriminate via sealed hierarchies + pattern matching. |
| `Outcome` extends `Value<A>` | Yes | Full Vavr ecosystem compatibility — all Value operations, conversions, for-comprehensions. |
| `AsyncOutcome` implements `CompletionStage<A>` directly? | **No** — provides `toCompletionStage()` view | Avoids semantic conflict: Outcome treats failure as a value, CompletionStage treats it as exception. Explicit view is safer and clearer than leaky interface implementation. |
| Separate `Outcome`/`AsyncOutcome` (not unified) | Yes | Keeps sync path zero-cost. Explicit boundary between sync and async. Inspired by neverthrow's `Result`/`ResultAsync`. |
| `Cause` is NOT `Throwable` | Correct | Causes are values, not control flow. `CauseException` bridge provided for interop. |
| Records for Success/Failure | Yes (Java 17) | Free equals/hashCode/toString, immutability, pattern matching ready. |
| Inner CF holds `Outcome`, not raw value | Yes | Domain errors never become exceptional completions internally. Clean separation. |
| `Outcome` is `Serializable` | Yes | Required for distributed caching. `AsyncOutcome` is not — it's an in-flight computation. |
| `CompositeCause` for error accumulation | Yes | Enables validation use cases (collect all errors). Flattening prevents nesting. Single-element unwrap keeps simple cases clean. |
| Executor model | Explicit only — no default `ForkJoinPool` variants | Mirrors `CompletableFuture` pattern. Prevents hidden thread-pool usage. Every async hop has a visible executor. |
| Null handling | Permitted in success values | Follows Vavr convention (`Some(null)` is valid). `Cause` must be non-null. |
| Exceptions in user functions | Auto-captured as `Cause` | All user-supplied functions in map/flatMap/recover are wrapped; thrown exceptions become `Failure(Cause.of(ex))`. The underlying CF never completes exceptionally for user code errors. |
| Static combinators location | On `Outcome` and `AsyncOutcome` directly | No separate `Outcomes` utility class. Discoverable via the type itself. |

---

## Open Items

Items deferred for future consideration:

1. **For-comprehension / do-notation support:** Vavr's `For` comprehension works with `Value<A>`. In theory, `Outcome` (as `Value<A>`) should participate in `For(...).yield(...)` chains. Investigate whether Vavr 1.0.1's `For` works seamlessly with `Outcome`, and if not, whether a dedicated `Outcome.For` builder is needed. This may also require a `bind`-style mechanism for early return on failure within imperative blocks.

---

## Inspiration & References

- **neverthrow** (TypeScript) — `Result<T,E>` / `ResultAsync<T,E>` design, sync/async API mirroring
- **ZIO** (Scala) — typed error channel concept (`ZIO[R, E, A]`)
- **Pragmatica Lite** (Java) — `Result<T>` / `Promise<T>` with fixed `Cause`, sync→async lifting
- **Vavr** — `Value<T>` contract, `Either`, `Try`, `Option` interop patterns
- **Kotlin Result** (michael-bull) — opinionated Result with binding/comprehension support
