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
- Vavr 1.0.1 — included as a **transitive compile dependency** (no manual declaration needed)
- SLF4J 2.0.16 — **optional** (`provided` scope); add it if you want async trace logging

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
    <version>0.1.0</version>
</dependency>
```

**Gradle:**

```groovy
repositories {
    maven { url 'https://jitpack.io' }
}

dependencies {
    implementation 'com.github.Gilmor.outcome:outcome-core:0.1.0'
}
```

If your project uses the Java Module System, add to your `module-info.java`:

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

// Terminal fold — always produces a wrapped result
Outcome<String> result = ok.fold(
    cause -> "Error: " + cause.message(),
    value -> "Got: " + value
);
// Success("Got: 42")
```

### AsyncOutcome&lt;T&gt; — asynchronous results

```java
import cz.gil.outcome.*;
import java.util.concurrent.ForkJoinPool;

// Run async with an explicit executor
AsyncOutcome<String> async = AsyncOutcome.supply(
    () -> fetchFromDb(), ForkJoinPool.commonPool()
);

// Chain transforms lazily
AsyncOutcome<String> upper = async.map(String::toUpperCase);

// Block and get a sync Outcome
Outcome<String> syncResult = upper.join();  // Success("HELLO")

// Failure propagates through the chain
AsyncOutcome<String> failing = AsyncOutcome.supply(
    () -> { throw new RuntimeException("db down"); }, ForkJoinPool.commonPool()
);
Outcome<String> failResult = failing.map(String::toUpperCase).join();
// failResult is Failure(ExceptionalCause)
```

### Vavr interop

```java
import cz.gil.outcome.*;
import io.vavr.control.Either;

Outcome<Integer> outcome = Outcome.success(42);

// To Vavr Either
Either<Cause, Integer> either = outcome.toEither();

// From Vavr Either
Outcome<Integer> back = either.fold(Outcome::failure, Outcome::success);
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
import java.io.IOException;

Cause simple    = Cause.of("validation failed");
Cause fromEx    = Cause.of(new IOException("disk full"));
Cause composite = Cause.all(Cause.of("field A empty"), Cause.of("field B invalid"));
```

## Learn More

| Document | Description |
|----------|-------------|
| [docs/guide.md](docs/guide.md) | Comprehensive guide |
| [docs/tutorial.md](docs/tutorial.md) | Step-by-step tutorial |
| [docs/migration.md](docs/migration.md) | Migration patterns from Optional / Try / exceptions |
| [docs/api-cookbook.md](docs/api-cookbook.md) | API cookbook & examples |
| [CHANGELOG.md](CHANGELOG.md) | Release notes |

## License

Apache 2.0 — see [LICENSE](LICENSE).
