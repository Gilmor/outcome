# Outcome — Railway-oriented error handling for Java

[![CI](https://github.com/Gilmor/outcome/actions/workflows/ci.yml/badge.svg)](https://github.com/Gilmor/outcome/actions/workflows/ci.yml)
[![JitPack](https://jitpack.io/v/Gilmor/outcome.svg)](https://jitpack.io/#Gilmor/outcome)
[![License](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](https://www.apache.org/licenses/LICENSE-2.0)

## What is Outcome?

Outcome is a lightweight Java library providing `Outcome<T>` and `AsyncOutcome<T>` — monadic types
that make error handling explicit, composable, and free of exception-based control flow.

Traditional Java error handling relies on exceptions for control flow, which breaks composition and
hides failure paths. `Optional` avoids exceptions but discards error details. Outcome gives you the
best of both: explicit, typed errors that compose naturally through `map`, `flatMap`, and `recover` —
without ever throwing. It integrates natively with [Vavr](https://vavr.io/) and supports both
synchronous and asynchronous result pipelines.

## Requirements

- Java 17 or later (uses sealed interfaces and records)
- Vavr 1.0.1 — included as a **transitive compile dependency** (no manual declaration needed).
  It is the only runtime dependency; the library does not log.

## Quick Start

### Add the dependency (via JitPack)

**Maven:**

```xml
<repositories>
    <repository>
        <id>jitpack.io</id>
        <url>https://jitpack.io</url>
    </repository>
</repositories>

<dependency>
    <groupId>com.github.Gilmor.outcome</groupId>
    <artifactId>outcome-core</artifactId>
    <version>0.2.1</version>
</dependency>
```

**Gradle:**

```groovy
repositories {
    maven { url 'https://jitpack.io' }
}

dependencies {
    implementation 'com.github.Gilmor.outcome:outcome-core:0.2.1'
}
```

If your project uses the Java Module System, add to your `module-info.java`:

<!-- doc-example: skip a directive of a module declaration, not code of a class -->
```java
requires cz.gil.outcome;
```

### Outcome&lt;T&gt; — synchronous results

```java
import cz.gil.outcome.*;

// Create results
Outcome<Integer> ok   = Outcome.success(42);
Outcome<Integer> fail = Outcome.failure(Cause.of("not found"));

// Capture exceptions automatically
Outcome<Integer> safe = Outcome.of(() -> Integer.parseInt("not-a-number"));
// safe == Failure(ExceptionalCause)

// Transform (no-ops on Failure)
Outcome<String> mapped  = ok.map(n -> "Value: " + n);   // Success("Value: 42")
Outcome<String> skipped = fail.map(n -> "Value: " + n);  // Failure unchanged

// Recover from failure
Outcome<Integer> recovered = fail.recover(cause -> -1);  // Success(-1)

// Terminal fold — returns the value itself, one function per state
String text = ok.fold(
    cause -> "Error: " + cause.message(),
    value -> "Got: " + value
);
// "Got: 42"

// The cause without a cast
String reason = fail.causeOption().map(Cause::message).getOrElse("no error");  // "not found"
```

An exception thrown by a function given to `map`, `flatMap`, `recover` and the like is captured as a
`Failure`; only fatal errors such as `OutOfMemoryError` are rethrown. `fold` leaves the `Outcome` world,
so any exception thrown by its functions reaches the caller.

### AsyncOutcome&lt;T&gt; — asynchronous results

```java
import cz.gil.outcome.*;
import java.time.Duration;
import java.util.concurrent.ForkJoinPool;

// Run async with an explicit executor
AsyncOutcome<String> async = AsyncOutcome.supply(
    () -> fetchFromDb(), ForkJoinPool.commonPool()
);

// Chain transforms; bound the wait
AsyncOutcome<String> upper = async
    .map(String::toUpperCase)
    .timeout(Duration.ofSeconds(2), Cause.of("database too slow"));

// Block and get a sync Outcome
Outcome<String> syncResult = upper.join();  // Success("HELLO")

// Failure propagates through the chain
AsyncOutcome<String> failing = AsyncOutcome.supply(
    () -> { throw new RuntimeException("db down"); }, ForkJoinPool.commonPool()
);
Outcome<String> failResult = failing.map(String::toUpperCase).join();
// failResult is Failure(ExceptionalCause)
```

For a callback API, complete the result by hand:

```java
import cz.gil.outcome.*;

AsyncOutcome.Promise<String> promise = AsyncOutcome.promise();
client.send("ping",
    reply -> promise.succeed(reply),
    error -> promise.fail(Cause.of(error)));

AsyncOutcome<Integer> length = promise.outcome().map(String::length);
```

Coming from `CompletableFuture`? See
[From CompletableFuture](docs/migration.md#6-from-completablefuture) for a method-by-method table.

### Vavr interop

```java
import cz.gil.outcome.*;
import io.vavr.control.Either;

Outcome<Integer> outcome = Outcome.success(42);

// To Vavr Either
Either<Cause, Integer> either = outcome.toEither();

// From Vavr Either
Outcome<Integer> back = Outcome.fromEither(either);
```

## Core Types

| Type | Description |
|------|-------------|
| `Cause` | Error value — `SimpleCause`, `ExceptionalCause`, or `CompositeCause` |
| `Outcome<T>` | Sealed sync result: `Success<T>` or `Failure<T>` |
| `AsyncOutcome<T>` | Async result wrapper; converts to `Outcome<T>` via `.join()` |
| `CauseException` | `RuntimeException` bridge for `CompletionStage` interop |

### Creating Cause values

```java
import cz.gil.outcome.*;
import java.io.IOException;

Cause simple    = Cause.of("validation failed");
Cause fromEx    = Cause.of(new IOException("disk full"));
Cause composite = Cause.all(Cause.of("field A empty"), Cause.of("field B invalid"));

fromEx.exception();  // Optional with the IOException; empty for the other two
```

## Learn More

| Document | Description |
|----------|-------------|
| [docs/guide.md](docs/guide.md) | Comprehensive guide |
| [docs/tutorial.md](docs/tutorial.md) | Step-by-step tutorial |
| [docs/migration.md](docs/migration.md) | Migration patterns from `Try`, `Either` and `CompletableFuture` |
| [docs/api-cookbook.md](docs/api-cookbook.md) | API cookbook: every method with a success and a failure path |
| [docs/examples.md](docs/examples.md) | End-to-end examples |
| [CHANGELOG.md](CHANGELOG.md) | Release notes |

## License

Apache 2.0 — see [LICENSE](LICENSE).
