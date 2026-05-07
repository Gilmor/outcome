# Outcome — Comprehensive Guide

This guide covers the full API surface of the Outcome library: error modeling with `Cause`,
synchronous result handling with `Outcome<T>`, asynchronous result handling with
`AsyncOutcome<T>`, Vavr interop, `CompletionStage` interop, and combinators.

**Prerequisites:** Java 17+, Vavr 1.0.1 (transitive dependency — no explicit declaration needed).
If you have not read the [README](../README.md) yet, start there for a quick-start overview.

**Import:** All types live in a single package. Add this once per file:

```java
import cz.gil.outcome.*;
```

For Vavr types referenced in examples, also import:

```java
import io.vavr.control.Either;
import io.vavr.control.Try;
import io.vavr.control.Option;
```

---

## Table of Contents

1. [Cause — Error Modeling](#1-cause--error-modeling)
2. [Outcome&lt;T&gt; — Synchronous Results](#2-outcomet--synchronous-results)
3. [AsyncOutcome&lt;T&gt; — Asynchronous Results](#3-asyncoutcomet--asynchronous-results)
4. [Combinators](#4-combinators)
5. [Vavr Interop](#5-vavr-interop)
6. [CompletionStage Interop](#6-completionstage-interop)

---

## 1. Cause — Error Modeling

`Cause` is the foundation of the error model. It is a plain interface (not sealed) so you can
define your own domain hierarchies while the library supplies three built-in implementations:

| Type | When to use |
|------|-------------|
| `SimpleCause` | Text-only error message |
| `ExceptionalCause` | Wraps an existing `Throwable` |
| `CompositeCause` | Aggregates multiple causes |

### 1.1 Intro: purpose and relation to README

The README shows the minimum — `Cause.of(String)` and `Cause.of(Throwable)`. This guide explains
all three concrete types, how they relate, and how to build typed domain errors on top.

### 1.2 Built-in Cause types

```java
import cz.gil.outcome.*;
import java.io.IOException;

// SimpleCause — plain text message
Cause simple = Cause.of("validation failed");
System.out.println(simple.message()); // "validation failed"

// ExceptionalCause — wraps a Throwable
Cause fromEx = Cause.of(new IOException("disk full"));
System.out.println(fromEx.message()); // "disk full"

// ExceptionalCause with explicit message
Cause contextual = Cause.of("file write failed", new IOException("disk full"));
System.out.println(contextual.message()); // "file write failed"

// CompositeCause — aggregates multiple causes
Cause composite = Cause.all(
    Cause.of("name is blank"),
    Cause.of("email is invalid"),
    Cause.of("age must be positive")
);
// composite is a CompositeCause with 3 elements

// Nested CompositeCauses are flattened automatically
Cause flat = Cause.all(
    Cause.of("a"),
    Cause.all(Cause.of("b"), Cause.of("c"))
);
// flat is a CompositeCause with 3 elements: [a, b, c]

// Single-element Cause.all() returns the element itself (no wrapping)
Cause single = Cause.all(Cause.of("only one"));
// single instanceof Cause.SimpleCause — not wrapped in CompositeCause
```

Pattern matching over the built-in types (Switch expressions, Java 21+). Since `Cause` is not
sealed, a `default` branch is required:

```java
import cz.gil.outcome.*;
import io.vavr.collection.Seq;

Cause cause = Cause.of(new RuntimeException("boom"));

switch (cause) {
    case Cause.SimpleCause sc ->
        System.out.println("Simple: " + sc.message());
    case Cause.ExceptionalCause ec ->
        System.out.println("Exception: " + ec.throwable().getClass().getSimpleName());
    case CompositeCause cc -> {
        Seq<Cause> parts = cc.causes();
        System.out.println("Composite: " + parts.size() + " causes");
    }
    default -> System.out.println("Custom cause: " + cause.message());
}
```

> **Note:** `Cause.SimpleCause` and `Cause.ExceptionalCause` are inner records of `Cause`.
> `CompositeCause` is a top-level class in `cz.gil.outcome`.

### 1.3 Custom sealed Cause hierarchy

Domain errors as a sealed hierarchy give you exhaustive pattern matching enforced by the compiler:

```java
import cz.gil.outcome.*;

// Define your domain error type
sealed interface PaymentError extends Cause
    permits PaymentError.InsufficientFunds, PaymentError.CardDeclined, PaymentError.NetworkTimeout {

    record InsufficientFunds(String accountId) implements PaymentError {
        @Override
        public String message() { return "Insufficient funds for account " + accountId; }
    }

    record CardDeclined(String cardId, String reason) implements PaymentError {
        @Override
        public String message() { return "Card " + cardId + " declined: " + reason; }
    }

    record NetworkTimeout(int retries) implements PaymentError {
        @Override
        public String message() { return "Network timeout after " + retries + " retries"; }
    }
}

// Use with Outcome
Outcome<Void> result = Outcome.failure(new PaymentError.InsufficientFunds("ACC-001"));

// Exhaustive pattern match — cast to PaymentError so compiler enforces all cases
if (result instanceof Outcome.Failure<Void> f && f.cause() instanceof PaymentError pe) {
    switch (pe) {
        case PaymentError.InsufficientFunds e ->
            System.out.println("Top up account " + e.accountId());
        case PaymentError.CardDeclined e ->
            System.out.println("Try another card: " + e.reason());
        case PaymentError.NetworkTimeout e ->
            System.out.println("Retried " + e.retries() + " times");
    }
}
```

---

## 2. Outcome&lt;T&gt; — Synchronous Results

`Outcome<T>` is a sealed interface with exactly two permitted subtypes: `Success<T>` and
`Failure<T>`. It implements Vavr's `Value<T>` and `java.io.Serializable`.

Method ordering covered in this section: **factories → transformations → side effects →
recovery → terminal → inspection → conversions → combinators** (combinators in Section 4).

### 2.1 Factories

```java
import cz.gil.outcome.*;
import java.io.IOException;

// success(T) — null is a valid success value
Outcome<String> ok   = Outcome.success("hello");
Outcome<String> okNull = Outcome.success(null);

// failure(Cause) — requires a non-null Cause
Outcome<String> fail = Outcome.failure(Cause.of("not found"));

// of(CheckedSupplier<T>) — captures any non-fatal Throwable
Outcome<Integer> parsed  = Outcome.of(() -> Integer.parseInt("42"));   // Success(42)
Outcome<Integer> invalid = Outcome.of(() -> Integer.parseInt("oops")); // Failure(ExceptionalCause)

// Fatal throwables (InterruptedException, LinkageError, ThreadDeath, VirtualMachineError)
// are rethrown immediately — never wrapped in Failure.

// narrow — safe covariant cast (advanced use)
Outcome<? extends Number> wide = Outcome.success(42);
Outcome<Number> narrowed = Outcome.narrow(wide); // same instance, type narrowed safely
```

### 2.2 Transformations

All transformations short-circuit: `map` / `flatMap` / `filter` no-op on `Failure`;
`mapCause` / `flatMapCause` no-op on `Success`.

```java
import cz.gil.outcome.*;

Outcome<String> ok   = Outcome.success("hello");
Outcome<String> fail = Outcome.failure(Cause.of("not found"));

// map — transforms the success value; no-op on Failure
Outcome<Integer> len    = ok.map(String::length);   // Success(5)
Outcome<Integer> lenFail = fail.map(String::length); // Failure("not found") unchanged

// flatMap — success value to Outcome; no-op on Failure
Outcome<String> upper = ok.flatMap(s -> Outcome.success(s.toUpperCase())); // Success("HELLO")

// mapCause — transforms the failure cause; no-op on Success
Outcome<String> enriched = fail.mapCause(c -> Cause.of("lookup error: " + c.message()));
// Failure("lookup error: not found")

// flatMapCause — failure cause to Outcome; no-op on Success
Outcome<String> recovered = fail.flatMapCause(c -> Outcome.success("default"));
// Success("default")

// filter — Success(v) where predicate is false becomes Failure with the supplied Cause
Outcome<String> filtered = ok.filter(
    s -> s.length() > 10,
    () -> Cause.of("string too short")
);
// Failure("string too short")

Outcome<String> passed = ok.filter(
    s -> s.length() > 2,
    () -> Cause.of("string too short")
);
// Success("hello")
```

### 2.3 Side effects

All side-effect methods return `this` for chaining. They do not change the outcome value.

```java
import cz.gil.outcome.*;

Outcome<String> ok   = Outcome.success("hello");
Outcome<String> fail = Outcome.failure(Cause.of("oops"));

// peek — runs on Success, no-op on Failure
ok.peek(v -> System.out.println("Value: " + v));     // prints "Value: hello"
fail.peek(v -> System.out.println("Value: " + v));   // nothing

// peekCause — runs on Failure, no-op on Success
fail.peekCause(c -> System.err.println("Error: " + c.message())); // prints "Error: oops"
ok.peekCause(c -> System.err.println("Error: " + c.message()));   // nothing

// tap — runs the appropriate action based on current state
ok.tap(
    v -> System.out.println("Success: " + v),
    c -> System.err.println("Failure: " + c.message())
);
// prints "Success: hello"

fail.tap(
    v -> System.out.println("Success: " + v),
    c -> System.err.println("Failure: " + c.message())
);
// prints "Failure: oops"

// Chaining side effects
Outcome<String> result = ok
    .peek(v -> log("got value: " + v))
    .peekCause(c -> metrics.increment("error"))
    .map(String::toUpperCase);
```

### 2.4 Recovery

```java
import cz.gil.outcome.*;

Outcome<String> fail = Outcome.failure(Cause.of("not found"));
Outcome<String> ok   = Outcome.success("hello");

// recover — Failure(cause) → Success(f(cause)); no-op on Success
Outcome<String> recovered = fail.recover(c -> "default");    // Success("default")
Outcome<String> noOp      = ok.recover(c -> "default");      // Success("hello") unchanged

// recoverWith — Failure → Outcome returned by f; no-op on Success
Outcome<String> alt = fail.recoverWith(c -> Outcome.success("fallback")); // Success("fallback")
Outcome<String> stillFail = fail.recoverWith(
    c -> Outcome.failure(Cause.of("still failed"))
); // Failure("still failed")

// orElse — on Failure, evaluates and returns the alternative Outcome; no-op on Success
Outcome<String> other = fail.orElse(() -> Outcome.success("alternative")); // Success("alternative")
Outcome<String> same  = ok.orElse(() -> Outcome.success("alternative"));   // Success("hello")
```

### 2.5 Terminal operations

`fold` is the primary catamorphism. **Important:** `fold()` returns `Outcome<R>`, not `R` directly.

```java
import cz.gil.outcome.*;

Outcome<String> ok   = Outcome.success("hello");
Outcome<String> fail = Outcome.failure(Cause.of("not found"));

// fold — applies the appropriate mapper; result is wrapped in Outcome<R>
Outcome<Integer> lenOk   = ok.fold(
    cause -> 0,           // called on Failure
    String::length        // called on Success
);
// Success(5)

Outcome<Integer> lenFail = fail.fold(
    cause -> 0,
    String::length
);
// Success(0) — fold ALWAYS produces a Success wrapping the returned value

// getOrElse — unwraps value or returns default (not an Outcome, returns T directly)
String value   = ok.getOrElse("n/a");   // "hello"
String missing = fail.getOrElse("n/a"); // "n/a"

// getOrElseGet — unwraps or computes default (inherited from Vavr Value<T>)
String computed = fail.getOrElse(() -> "default value"); // "default value"

// get — inherited from Value<T>; throws on Failure (use with care)
String raw = ok.get(); // "hello"
// fail.get() throws NoSuchElementException
```

### 2.6 Inspection and pattern matching

```java
import cz.gil.outcome.*;

Outcome<String> ok   = Outcome.success("hello");
Outcome<String> fail = Outcome.failure(Cause.of("oops"));

// Boolean guards
System.out.println(ok.isSuccess());   // true
System.out.println(ok.isFailure());   // false
System.out.println(ok.isEmpty());     // false (isEmpty == isFailure for Outcome)
System.out.println(fail.isEmpty());   // true

// instanceof pattern matching (Java 16+)
if (ok instanceof Outcome.Success<String> s) {
    System.out.println("Value: " + s.value()); // "Value: hello"
}

if (fail instanceof Outcome.Failure<String> f) {
    System.out.println("Cause: " + f.cause().message()); // "Cause: oops"
}

// Switch expression with sealed subtypes (Java 21+)
String msg = switch (ok) {
    case Outcome.Success<String> s -> "Got: " + s.value();
    case Outcome.Failure<String> f -> "Error: " + f.cause().message();
};
System.out.println(msg); // "Got: hello"
```

### 2.7 Conversions

```java
import cz.gil.outcome.*;
import io.vavr.control.Either;
import io.vavr.control.Try;
import io.vavr.control.Option;
import java.util.concurrent.ForkJoinPool;

Outcome<String> ok   = Outcome.success("hello");
Outcome<String> fail = Outcome.failure(Cause.of("oops"));

// toEither() — Right on Success, Left on Failure
Either<Cause, String> rightEither = ok.toEither();    // Right("hello")
Either<Cause, String> leftEither  = fail.toEither();  // Left(SimpleCause("oops"))

// toTry() — Success on success, Failure(CauseException) on failure
Try<String> success = ok.toTry();                      // Try.success("hello")
Try<String> failure = fail.toTry();                    // Try.failure(CauseException)
// failure.getCause() instanceof CauseException
// ((CauseException) failure.getCause()).cause().message() == "oops"

// toOption() — Some on Success, None on Failure (inherited from Vavr Value<T> default, not overridden)
Option<String> some = ok.toOption();    // Some("hello")
Option<String> none = fail.toOption();  // None — Cause is lost (unlike toEither/toTry)

// toAsync() — lifts to immediately-completed AsyncOutcome (no executor needed)
AsyncOutcome<String> async = ok.toAsync();

// toAsync(Executor) — schedules the outcome resolution on a given executor
AsyncOutcome<String> asyncOnPool = ok.toAsync(ForkJoinPool.commonPool());
```

---

## 3. AsyncOutcome&lt;T&gt; — Asynchronous Results

`AsyncOutcome<T>` wraps a `CompletableFuture<Outcome<T>>`. The internal future **never
completes exceptionally** — all errors from user-supplied code are captured as
`Failure(Cause.of(throwable))`.

### 3.1 Factories

```java
import cz.gil.outcome.*;
import java.util.concurrent.*;

// success / failure — immediately-completed instances
AsyncOutcome<String> ok   = AsyncOutcome.success("hello");
AsyncOutcome<String> fail = AsyncOutcome.failure(Cause.of("not found"));

// of(CompletableFuture<T>) — wraps a raw future; exceptions become Failure
CompletableFuture<String> rawFuture = CompletableFuture.completedFuture("hello");
AsyncOutcome<String> fromFuture = AsyncOutcome.of(rawFuture);

CompletableFuture<String> failingFuture = CompletableFuture.failedFuture(
    new RuntimeException("db down")
);
AsyncOutcome<String> fromFailing = AsyncOutcome.of(failingFuture);
// join() → Failure(ExceptionalCause("db down"))

// supply(Supplier<T>, Executor) — runs supplier on executor; exceptions captured
AsyncOutcome<String> async = AsyncOutcome.supply(
    () -> fetchFromDatabase(),
    ForkJoinPool.commonPool()
);
// WRONG: supply(supplier) does NOT exist — executor is always required

// supplyOutcome(Supplier<Outcome<T>>, Executor) — when supplier already returns Outcome
AsyncOutcome<String> fromOutcome = AsyncOutcome.supplyOutcome(
    () -> Outcome.of(() -> fetchFromDatabase()),
    ForkJoinPool.commonPool()
);
```

### 3.2 Executor model

Every chaining operation that can run user-supplied code has two overloads:

```java
// Without executor — continuation runs on the thread that completes the upstream stage
AsyncOutcome<Integer> len = async.map(String::length);

// With executor — continuation is submitted to the given executor
AsyncOutcome<Integer> lenOnPool = async.map(String::length, ForkJoinPool.commonPool());
```

**Why this matters:** Unlike `CompletableFuture.thenApply()` (which may use `ForkJoinPool`
silently), `AsyncOutcome` never picks an executor on your behalf. Without an explicit `Executor`,
the continuation runs on whatever thread completes the upstream stage — which could be the
calling thread for already-completed instances, or the executor thread for pending ones.
Choose the explicit overload whenever thread affinity matters (e.g., non-thread-safe resources,
I/O, or avoiding ForkJoinPool saturation).

### 3.3 Transformations

```java
import cz.gil.outcome.*;
import java.util.concurrent.*;

Executor pool = ForkJoinPool.commonPool();

AsyncOutcome<String> ok   = AsyncOutcome.success("hello");
AsyncOutcome<String> fail = AsyncOutcome.failure(Cause.of("oops"));

// map — Success value → U; no-op on Failure
AsyncOutcome<Integer> len = ok.map(String::length);           // async Success(5)
AsyncOutcome<Integer> same = fail.map(String::length);        // async Failure("oops")

// map with executor
AsyncOutcome<Integer> lenOnPool = ok.map(String::length, pool);

// flatMap — Success value → Outcome<U>; no-op on Failure
AsyncOutcome<String> upper = ok.flatMap(
    s -> Outcome.success(s.toUpperCase())
);

// flatMap with executor
AsyncOutcome<String> upperOnPool = ok.flatMap(
    s -> Outcome.success(s.toUpperCase()), pool
);

// mapAsync — Success value → CompletableFuture<U>; integrates raw futures
AsyncOutcome<String> fromFuture = ok.mapAsync(
    s -> CompletableFuture.supplyAsync(s::toUpperCase, pool)
);

// mapAsync with executor — the mapper itself runs on the given executor
AsyncOutcome<String> fromFutureOnPool = ok.mapAsync(
    s -> CompletableFuture.supplyAsync(s::toUpperCase, pool), pool
);

// flatMapAsync — Success value → AsyncOutcome<U>; uses thenCompose internally
// Unlike flatMap (which takes Outcome-returning function), flatMapAsync takes
// an AsyncOutcome-returning function — use when the mapping is itself async.
AsyncOutcome<String> fromFutureAsync = ok.flatMapAsync(
    s -> AsyncOutcome.supply(s::toUpperCase, pool)
);
```

### 3.4 Side effects

```java
import cz.gil.outcome.*;
import java.util.concurrent.*;

Executor pool = ForkJoinPool.commonPool();

AsyncOutcome<String> ok   = AsyncOutcome.success("hello");
AsyncOutcome<String> fail = AsyncOutcome.failure(Cause.of("oops"));

// peek — runs on Success, no-op on Failure; returns AsyncOutcome<T> for chaining
ok.peek(v -> System.out.println("Value: " + v)).join();   // prints "Value: hello"
fail.peek(v -> System.out.println("Value: " + v)).join(); // nothing

// peek with executor
ok.peek(v -> System.out.println("Value: " + v), pool).join();

// peekCause — runs on Failure, no-op on Success
fail.peekCause(c -> System.err.println("Error: " + c.message())).join(); // prints error

// tap — runs appropriate action
ok.tap(
    v -> System.out.println("ok: " + v),
    c -> System.err.println("err: " + c.message())
).join(); // prints "ok: hello"
```

### 3.5 Recovery

```java
import cz.gil.outcome.*;
import java.util.concurrent.*;

Executor pool = ForkJoinPool.commonPool();
AsyncOutcome<String> fail = AsyncOutcome.failure(Cause.of("not found"));
AsyncOutcome<String> ok   = AsyncOutcome.success("hello");

// recover — Failure(cause) → Success(f(cause)); no-op on Success
Outcome<String> recovered = fail.recover(c -> "default").join(); // Success("default")
Outcome<String> noOp      = ok.recover(c -> "default").join();   // Success("hello")

// recover with executor
fail.recover(c -> "default", pool).join();

// recoverWith — Failure → AsyncOutcome returned by f
fail.recoverWith(c -> AsyncOutcome.success("fallback")).join(); // Success("fallback")

// orElse — on Failure, evaluates and returns the alternative AsyncOutcome
fail.orElse(() -> AsyncOutcome.success("alternative")).join();  // Success("alternative")
```

### 3.6 Terminal operations

```java
import cz.gil.outcome.*;
import java.time.Duration;
import java.util.concurrent.*;

AsyncOutcome<String> ok   = AsyncOutcome.success("hello");
AsyncOutcome<String> fail = AsyncOutcome.failure(Cause.of("oops"));

// fold — applies the appropriate mapper; returns AsyncOutcome<R>
AsyncOutcome<Integer> folded = ok.fold(
    cause -> 0,
    String::length
);
Outcome<Integer> result = folded.join(); // Success(5)

AsyncOutcome<Integer> foldedFail = fail.fold(
    cause -> 0,
    String::length
);
Outcome<Integer> resultFail = foldedFail.join(); // Success(0)

// fold with executor
AsyncOutcome<Integer> foldedOnPool = ok.fold(
    cause -> 0,
    String::length,
    ForkJoinPool.commonPool()
);

// join() — blocks indefinitely; never throws; returns Outcome<T>
Outcome<String> sync = ok.join();   // Success("hello")
Outcome<String> syncF = fail.join(); // Failure("oops")

// join(Duration) — blocks up to the given timeout
Outcome<String> timedOk = ok.join(Duration.ofSeconds(5)); // Success("hello")

// Slow async that exceeds the timeout
AsyncOutcome<String> slow = AsyncOutcome.supply(
    () -> { Thread.sleep(10_000); return "result"; },
    ForkJoinPool.commonPool()
);
Outcome<String> timedOut = slow.join(Duration.ofMillis(100));
// Failure(SimpleCause("Timeout after PT0.1S"))
```

### 3.7 Timeout

```java
import cz.gil.outcome.*;
import java.time.Duration;
import java.util.concurrent.*;

Cause timeoutCause = Cause.of("payment gateway timed out");

AsyncOutcome<String> response = AsyncOutcome.supply(
    () -> callExternalApi(), ForkJoinPool.commonPool()
);

// timeout — if the computation doesn't finish within the duration,
// produces Failure(timeoutCause). Does NOT cancel the underlying computation.
AsyncOutcome<String> withTimeout = response.timeout(Duration.ofSeconds(3), timeoutCause);
Outcome<String> syncResult = withTimeout.join();
// If callExternalApi() returns within 3s → preserves the original Success or Failure
// If it takes longer → Failure(timeoutCause)
```

> **Behaviour note:** `timeout()` is non-cancelling. It creates a copy of the underlying future
> and races it against a scheduled timeout. Whichever completes first wins — if the computation
> finishes before the deadline, its result is preserved; if the timeout fires first, the result
> is `Failure(timeoutCause)`. The original underlying computation continues running either way.

### 3.8 Conversions

```java
import cz.gil.outcome.*;
import java.util.concurrent.*;

AsyncOutcome<String> ok   = AsyncOutcome.success("hello");
AsyncOutcome<String> fail = AsyncOutcome.failure(Cause.of("oops"));

// toCompletionStage() — Success completes normally; Failure completes exceptionally with CauseException
CompletionStage<String> stage = ok.toCompletionStage();
// stage.toCompletableFuture().get() == "hello"

CompletionStage<String> failStage = fail.toCompletionStage();
// failStage.toCompletableFuture().get() throws ExecutionException
// ExecutionException.getCause() instanceof CauseException
// ((CauseException) ...).cause().message() == "oops"

// toCompletableFuture() — returns CompletableFuture<Outcome<T>> — lossless; full Outcome preserved
CompletableFuture<Outcome<String>> raw = ok.toCompletableFuture();
Outcome<String> result = raw.get(); // Success("hello"), no exception thrown
```

### 3.9 Trace logging

`AsyncOutcome` emits `TRACE`-level log messages via SLF4J. SLF4J is an **optional** dependency
(provided scope) — if no binding is present at runtime, all log calls are silently discarded at
zero cost.

Log format:

```
operation=<method> stage=<phase> [key=value ...]
```

Example entries:

```
operation=supply  stage=executor_handoff  executor=ForkJoinPool
operation=map     stage=failure_capture   cause_type=IOException  message=disk full
```

To enable trace output, add a binding to your runtime classpath, e.g. with Maven:

```xml
<dependency>
    <groupId>org.slf4j</groupId>
    <artifactId>slf4j-simple</artifactId>
    <version>2.0.16</version>
    <scope>test</scope>
</dependency>
```

Only `AsyncOutcome` emits trace logs. `Outcome<T>` is synchronous and has no logging.

---

## 4. Combinators

Combinators operate over multiple `Outcome` or `AsyncOutcome` instances.
They are available as static methods on both `Outcome` and `AsyncOutcome`.

### 4.1 Fail-fast combinators

Stop at the first failure; remaining computations are not evaluated.

```java
import cz.gil.outcome.*;
import io.vavr.collection.Seq;

// zip — combines 2–8 outcomes into a Tuple; fails on first Failure
Outcome<String> a = Outcome.success("hello");
Outcome<Integer> b = Outcome.success(42);
Outcome<io.vavr.Tuple2<String, Integer>> zipped = Outcome.zip(a, b);
// Success(Tuple2("hello", 42))

Outcome<String> c = Outcome.failure(Cause.of("c failed"));
Outcome<io.vavr.Tuple2<String, Integer>> failedZip = Outcome.zip(a, c);
// Failure("c failed") — short-circuits, returns the first Failure found

// Up to 8 arguments supported: Outcome.zip(o1, o2, o3, o4, o5, o6, o7, o8)

// sequence — Iterable<Outcome<T>> → Outcome<Seq<T>>; stops at first Failure
java.util.List<Outcome<String>> items = java.util.List.of(
    Outcome.success("a"),
    Outcome.success("b"),
    Outcome.success("c")
);
Outcome<Seq<String>> seq = Outcome.sequence(items);
// Success([a, b, c])

java.util.List<Outcome<String>> withFailure = java.util.List.of(
    Outcome.success("a"),
    Outcome.failure(Cause.of("b failed")),
    Outcome.success("c")
);
Outcome<Seq<String>> failedSeq = Outcome.sequence(withFailure);
// Failure("b failed") — stops at first failure

// traverse — maps each element to Outcome then sequences; stops at first Failure
java.util.List<String> names = java.util.List.of("alice", "bob");
Outcome<Seq<String>> traversed = Outcome.traverse(
    names,
    name -> name.isBlank()
        ? Outcome.failure(Cause.of("name is blank"))
        : Outcome.success(name.toUpperCase())
);
// Success([ALICE, BOB])
```

**AsyncOutcome fail-fast combinators** — same signatures, returned type is `AsyncOutcome`:

```java
import cz.gil.outcome.*;
import java.util.concurrent.*;

AsyncOutcome<String> asyncA = AsyncOutcome.success("hello");
AsyncOutcome<Integer> asyncB = AsyncOutcome.success(42);

AsyncOutcome<io.vavr.Tuple2<String, Integer>> asyncZipped = AsyncOutcome.zip(asyncA, asyncB);
Outcome<io.vavr.Tuple2<String, Integer>> result = asyncZipped.join();
// Success(Tuple2("hello", 42))
```

### 4.2 Accumulating combinators

Collect **all** failures into a `CompositeCause` before returning. Use when you want to report
all validation errors at once rather than stopping at the first.

```java
import cz.gil.outcome.*;
import io.vavr.collection.Seq;

Outcome<String> a = Outcome.success("hello");
Outcome<Integer> b = Outcome.failure(Cause.of("b invalid"));
Outcome<Boolean> c = Outcome.failure(Cause.of("c invalid"));

// zipAccumulating — collects all failures into CompositeCause
Outcome<io.vavr.Tuple3<String, Integer, Boolean>> zipped =
    Outcome.zipAccumulating(a, b, c);
// Failure(CompositeCause([b invalid, c invalid]))

// All succeed → Success(Tuple)
Outcome<io.vavr.Tuple2<String, Integer>> allOk = Outcome.zipAccumulating(
    Outcome.success("hello"),
    Outcome.success(42)
);
// Success(Tuple2("hello", 42))

// sequenceAccumulating — collects all Failure causes
java.util.List<Outcome<String>> mixed = java.util.List.of(
    Outcome.success("a"),
    Outcome.failure(Cause.of("b failed")),
    Outcome.failure(Cause.of("c failed"))
);
Outcome<Seq<String>> accSeq = Outcome.sequenceAccumulating(mixed);
// Failure(CompositeCause([b failed, c failed]))

// traverseAccumulating — maps + accumulates
java.util.List<Integer> ids = java.util.List.of(1, -2, 3, -4);
Outcome<Seq<Integer>> validated = Outcome.traverseAccumulating(
    ids,
    id -> id > 0
        ? Outcome.success(id)
        : Outcome.failure(Cause.of("invalid id: " + id))
);
// Failure(CompositeCause([invalid id: -2, invalid id: -4]))
```

**AsyncOutcome accumulating combinators** — same signatures with `AsyncOutcome`:

```java
import cz.gil.outcome.*;

AsyncOutcome<String> asyncA = AsyncOutcome.success("x");
AsyncOutcome<String> asyncB = AsyncOutcome.failure(Cause.of("y failed"));
AsyncOutcome<String> asyncC = AsyncOutcome.failure(Cause.of("z failed"));

AsyncOutcome<io.vavr.Tuple3<String, String, String>> accAsync =
    AsyncOutcome.zipAccumulating(asyncA, asyncB, asyncC);
Outcome<io.vavr.Tuple3<String, String, String>> r = accAsync.join();
// Failure(CompositeCause([y failed, z failed]))
```

### 4.3 Race combinators (AsyncOutcome only)

```java
import cz.gil.outcome.*;
import java.util.concurrent.*;

Executor pool = ForkJoinPool.commonPool();

AsyncOutcome<String> fast = AsyncOutcome.supply(
    () -> { Thread.sleep(10); return "fast"; }, pool
);
AsyncOutcome<String> slow = AsyncOutcome.supply(
    () -> { Thread.sleep(500); return "slow"; }, pool
);
AsyncOutcome<String> failing = AsyncOutcome.failure(Cause.of("service down"));

// firstSuccess — resolves with the first Success; if ALL fail, accumulates all causes
AsyncOutcome<String> winner = AsyncOutcome.firstSuccess(failing, fast, slow);
Outcome<String> result = winner.join(); // Success("fast")

// All failing → Failure with all accumulated causes
AsyncOutcome<String> allFail = AsyncOutcome.firstSuccess(
    AsyncOutcome.failure(Cause.of("a down")),
    AsyncOutcome.failure(Cause.of("b down"))
);
Outcome<String> failed = allFail.join(); // Failure(CompositeCause([a down, b down]))

// any — resolves with the first to complete regardless of success or failure
AsyncOutcome<String> anyResult = AsyncOutcome.any(fast, slow);
Outcome<String> anyOutcome = anyResult.join(); // Success("fast") (wins the race)
```

---

## 5. Vavr Interop

`Outcome<T>` implements `io.vavr.Value<T>`, giving it full Vavr interoperability.

### 5.1 Value&lt;T&gt; contract

`Value<T>` is the base Vavr trait for container types. The methods you use most often:

| Method | Success | Failure |
|--------|---------|---------|
| `get()` | Returns the value | Throws `NoSuchElementException` |
| `isEmpty()` | `false` | `true` |
| `isSingleValued()` | `true` | `true` |
| `isAsync()` | `false` | `false` |
| `isLazy()` | `false` | `false` |
| `iterator()` | Single-element iterator | Empty iterator |
| `toJavaOptional()` | `Optional.of(value)` | `Optional.empty()` |

```java
import cz.gil.outcome.*;
import java.util.Optional;

Outcome<String> ok   = Outcome.success("hello");
Outcome<String> fail = Outcome.failure(Cause.of("oops"));

// Standard Value<T> usage
Optional<String> present = ok.toJavaOptional();   // Optional.of("hello")
Optional<String> empty   = fail.toJavaOptional(); // Optional.empty()

// Outcome.map returns Outcome<U> — Vavr's Value<T> contract is satisfied
Outcome<Integer> mapped = ok.map(String::length); // Success(5)
```

### 5.2 Either interop

```java
import cz.gil.outcome.*;
import io.vavr.control.Either;

Outcome<String> ok   = Outcome.success("hello");
Outcome<String> fail = Outcome.failure(Cause.of("not found"));

// Outcome → Either
Either<Cause, String> right = ok.toEither();   // Either.right("hello")
Either<Cause, String> left  = fail.toEither(); // Either.left(SimpleCause("not found"))

// Either → Outcome
Either<Cause, String> someRight = Either.right("world");
Outcome<String> fromRight = Outcome.fromEither(someRight); // Success("world")

Either<Cause, String> someLeft = Either.left(Cause.of("error"));
Outcome<String> fromLeft = Outcome.fromEither(someLeft); // Failure("error")
```

### 5.3 Try interop

`toTry()` is **overridden** (not the default Vavr implementation) to preserve the `Cause`
inside a `CauseException`, enabling a lossless round-trip via `fromTry()`.

```java
import cz.gil.outcome.*;
import io.vavr.control.Try;

Outcome<String> ok   = Outcome.success("hello");
Outcome<String> fail = Outcome.failure(Cause.of("not found"));

// Outcome → Try
Try<String> success = ok.toTry();   // Try.success("hello")
Try<String> failure = fail.toTry(); // Try.failure(CauseException("not found"))

// Extract cause back from Try
Throwable t = failure.getCause();             // CauseException
Cause recovered = ((CauseException) t).cause(); // SimpleCause("not found")

// Try → Outcome
Outcome<String> back = Outcome.fromTry(success); // Success("hello")
Outcome<String> backFail = Outcome.fromTry(failure);
// Failure(SimpleCause("not found")) — CauseException is unwrapped, Cause preserved

// Try.failure wrapping a non-CauseException
Try<String> rawFail = Try.failure(new RuntimeException("boom"));
Outcome<String> wrapped = Outcome.fromTry(rawFail);
// Failure(ExceptionalCause("boom"))
```

### 5.4 Option interop

```java
import cz.gil.outcome.*;
import io.vavr.control.Option;

Outcome<String> ok   = Outcome.success("hello");
Outcome<String> fail = Outcome.failure(Cause.of("not found"));

// Outcome → Option
Option<String> some = ok.toOption();   // Some("hello")
Option<String> none = fail.toOption(); // None

// Option → Outcome (requires Cause supplier for the None case)
Option<String> opt = Option.of("world");
Outcome<String> fromSome = Outcome.fromOption(opt, () -> Cause.of("missing"));
// Success("world")

Outcome<String> fromNone = Outcome.fromOption(Option.none(), () -> Cause.of("missing"));
// Failure("missing")
```

---

## 6. CompletionStage Interop

`AsyncOutcome<T>` provides two conversion methods with different trade-offs:

| Method | Return type | Failure behaviour | Use case |
|--------|-------------|-------------------|----------|
| `toCompletionStage()` | `CompletionStage<T>` | Completes exceptionally with `CauseException` | Framework integration |
| `toCompletableFuture()` | `CompletableFuture<Outcome<T>>` | Never exceptional; full `Outcome` preserved | Manual `Outcome`-aware processing |

### 6.1 toCompletionStage()

`Success(v)` → completes normally with `v`.
`Failure(cause)` → completes exceptionally with `CauseException(cause)`.

```java
import cz.gil.outcome.*;
import java.util.concurrent.*;

AsyncOutcome<String> ok   = AsyncOutcome.success("hello");
AsyncOutcome<String> fail = AsyncOutcome.failure(Cause.of("not found"));

// Success case
CompletionStage<String> stage = ok.toCompletionStage();
stage.thenAccept(v -> System.out.println("Got: " + v)); // "Got: hello"

// Failure case — CompletionStage integration pattern
fail.toCompletionStage().exceptionally(ex -> {
    if (ex instanceof CauseException ce) {
        Cause cause = ce.cause();
        System.err.println("Typed error: " + cause.message()); // "not found"
    }
    return "fallback";
});

// Spring / reactive-style usage — framework calls thenApply chains normally
CompletionStage<String> pipeline = ok.toCompletionStage()
    .thenApply(String::toUpperCase)
    .exceptionally(ex -> "ERROR");
```

### 6.2 toCompletableFuture()

Returns `CompletableFuture<Outcome<T>>` — the underlying future with the full `Outcome`
preserved. This future **never completes exceptionally** for user-code errors.

```java
import cz.gil.outcome.*;
import java.util.concurrent.*;

AsyncOutcome<String> ok   = AsyncOutcome.success("hello");
AsyncOutcome<String> fail = AsyncOutcome.failure(Cause.of("oops"));

// Lossless — Outcome<T> accessible directly
CompletableFuture<Outcome<String>> rawOk = ok.toCompletableFuture();
Outcome<String> result = rawOk.get(); // Success("hello") — no exception thrown

CompletableFuture<Outcome<String>> rawFail = fail.toCompletableFuture();
Outcome<String> failResult = rawFail.get(); // Failure("oops") — still no exception

// Pattern match on the result
if (failResult instanceof Outcome.Failure<String> f) {
    System.out.println("Cause: " + f.cause().message()); // "oops"
}
```

**When to use which:**

- `toCompletionStage()` — integrate with frameworks that expect `CompletionStage<T>` (Spring WebFlux,
  Helidon, JAX-RS async, `thenApply` chains). Callers must handle `CauseException` in `exceptionally`.
- `toCompletableFuture()` — when you control the consumer and want the `Outcome` directly without
  exception handling ceremony. Preferred for manual async pipelines and test code.

### 6.3 CauseException — extracting the typed Cause

`CauseException` is a `RuntimeException` that bridges `Cause` to exception-based APIs.
Use `cause()` (not `getCause()`) to retrieve the original typed `Cause`:

```java
import cz.gil.outcome.*;
import java.io.IOException;
import java.util.concurrent.*;

// Direct construction
CauseException ex = new CauseException(Cause.of("not found"));
Cause cause = ex.cause();        // the typed Cause (SimpleCause)
String msg   = ex.getMessage();  // "not found" — standard exception message
Throwable t  = ex.getCause();    // null — no underlying throwable

// ExceptionalCause preserves the Java throwable chain
CauseException ex2 = new CauseException(Cause.of(new IOException("disk full")));
Throwable underlying = ex2.getCause(); // instanceof IOException

// Convenient shorthand via Cause.toException()
CauseException ex3 = Cause.of("timeout").toException();

// Recovery pattern with CompletionStage
AsyncOutcome<String> failing = AsyncOutcome.failure(Cause.of("not found"));

failing.toCompletionStage()
    .exceptionally(throwable -> {
        // throwable may be wrapped in ExecutionException when using .get()
        Throwable actual = throwable instanceof ExecutionException ee
            ? ee.getCause()
            : throwable;

        if (actual instanceof CauseException ce) {
            Cause recovered = ce.cause();
            if (recovered instanceof Cause.SimpleCause sc) {
                System.out.println("Handled: " + sc.message());
            }
        }
        return "fallback";
    });
```

---

## Summary

| Type | Synchronous? | Vavr Value? | Serializable? |
|------|-------------|-------------|---------------|
| `Outcome<T>` | Yes | Yes | Yes |
| `AsyncOutcome<T>` | No (wraps `CompletableFuture`) | No | No |
| `Cause` | N/A | No | Yes |
| `CauseException` | N/A | No | Yes |

All types live in `cz.gil.outcome`. Single import covers everything:

```java
import cz.gil.outcome.*;
```

For Java Module System projects:

```java
requires cz.gil.outcome;
```

**Next steps** (coming in future releases):
- Tutorial — step-by-step guide building a real feature from scratch
- Migration patterns — migrating from `Optional`, `Try`, and checked exceptions
- API cookbook — quick-reference recipes for common patterns
