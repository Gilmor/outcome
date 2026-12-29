# Outcome — Migration Patterns

This guide shows how to migrate incrementally from common Java error-handling approaches to the
Outcome library. You do not need a big-bang rewrite — migrate one method at a time, one layer at
a time, and keep existing callers working throughout.

**Who this is for:** Java developers currently using Vavr `Try` or `Either`, or raw
`CompletableFuture`, who want to adopt `Outcome` and `AsyncOutcome` for new or existing code.

**Import:** All Outcome types live in a single package. Add this once per file:

```java
import cz.gil.outcome.*;
```

For Vavr types referenced in before-examples:

```java
import io.vavr.control.Either;
import io.vavr.control.Try;
```

---

## Table of Contents

1. [Migration Quick-Reference](#1-migration-quick-reference)
2. [Pattern 1 — `Try<T>` → `Outcome<T>`](#2-pattern-1--tryt--outcomet)
3. [Pattern 2 — Raw `CompletableFuture<T>` → `AsyncOutcome<T>`](#3-pattern-2--raw-completablefuturet--asyncoutcomet)
4. [Pattern 3 — `CompletableFuture<Either<Cause,T>>` → `AsyncOutcome<T>`](#4-pattern-3--completablefutureeithercauset--asyncoutcomet)
5. [Incremental Migration Strategy](#5-incremental-migration-strategy)
6. [From CompletableFuture](#6-from-completablefuture)

---

## 1. Migration Quick-Reference

All factory methods and bridge conversions at a glance:

| From | To | Factory / Bridge |
|------|----|-----------------|
| `Try<T>` | `Outcome<T>` | `Outcome.fromTry(tryValue)` |
| `Either<Cause, T>` | `Outcome<T>` | `Outcome.fromEither(either)` |
| `CompletableFuture<T>` | `AsyncOutcome<T>` | `AsyncOutcome.of(cf)` |
| `CompletableFuture<T>` (typed errors) | `AsyncOutcome<T>` | `AsyncOutcome.of(cf, errorMapper)` |
| `CompletableFuture<Either<Cause,T>>` | `AsyncOutcome<T>` | `AsyncOutcome.of(cf).flatMap(e -> Outcome.fromEither(e))` |
| `CompletableFuture<Outcome<T>>` | `AsyncOutcome<T>` | `AsyncOutcome.fromCompletableFuture(cf)` |
| a callback API | `AsyncOutcome<T>` | `AsyncOutcome.promise()` |
| `CheckedSupplier<T>` (new code) | `Outcome<T>` | `Outcome.of(supplier)` |
| `Outcome<T>` → async | `AsyncOutcome<T>` | `outcome.toAsync()` or `outcome.toAsync(executor)` |
| `Outcome<T>` (run async) | `AsyncOutcome<T>` | `AsyncOutcome.supplyOutcome(supplier, executor)` |
| **Backward compat** | | |
| `Outcome<T>` | `Either<Cause,T>` | `outcome.toEither()` |
| `Outcome<T>` | `Try<T>` | `outcome.toTry()` |
| `Outcome<T>` | `Validation<Cause,T>` | `outcome.toValidation()` |
| `AsyncOutcome<T>` | `CompletionStage<T>` | `ao.toCompletionStage()` (failure → `CauseException`) |
| `AsyncOutcome<T>` | `CompletableFuture<Outcome<T>>` | `ao.toCompletableFuture()` (lossless) |
| `AsyncOutcome<T>` | `Outcome<T>` | `ao.join()` or `ao.join(Duration)` (blocking) |

> **Note:** `toCompletionStage()` is on `AsyncOutcome`, **not** on `Outcome`. To get a
> `CompletionStage` from a sync `Outcome`, lift it first: `outcome.toAsync().toCompletionStage()`.

---

## 2. Pattern 1 — `Try<T>` → `Outcome<T>`

### 2.1 Before: code using `Try`

```java
import cz.gil.outcome.*;
import io.vavr.control.Try;

// Repository returns Try<User>
public Try<User> findUser(String id) {
    return Try.of(() -> database.load(id));
}

// Caller
Try<User> result = findUser("u-1");
User user = result.getOrElseThrow(ex -> new RuntimeException("not found", ex));
```

### 2.2 After: convert at the boundary with `Outcome.fromTry`

`Outcome.fromTry(Try<T>)` wraps the failure as an `ExceptionalCause` preserving the original
exception.

```java
import cz.gil.outcome.*;
import io.vavr.control.Try;

// Repository still returns Try<User> (unchanged — migrate independently)
public Try<User> findUser(String id) {
    return Try.of(() -> database.load(id));
}

// Service layer converts at the boundary
public Outcome<User> getUser(String id) {
    Try<User> tryResult = findUser(id);
    return Outcome.fromTry(tryResult);
    // On failure: Outcome.failure(Cause.of(throwable)) — ExceptionalCause wrapping the original
}

// Caller uses Outcome
Outcome<User> result = getUser("u-1");
result.peek(user -> System.out.println("Found: " + user.name()));
result.peekCause(cause -> System.err.println("Error: " + cause.message()));
```

### 2.3 Backward compatibility: `outcome.toTry()`

Callers still expecting `Try` can get it back without any code changes on their side:

```java
import cz.gil.outcome.*;
import io.vavr.control.Try;

Outcome<User> outcome = getUser("u-1");

// Convert back for legacy callers — lossless via CauseException
Try<User> tryForLegacyCaller = outcome.toTry();
```

`toTry()` is lossless: `CauseException` wraps the `Cause` so the caller can inspect the original
error through the exception if needed. `Outcome.fromTry` gives the original `Cause` back.

### 2.4 Incremental approach

Migrate method by method, one layer at a time:

1. Leave the repository as-is (returns `Try<User>`).
2. Add `Outcome.fromTry(...)` in the service layer — one method at a time.
3. Keep the controller returning `Try<User>` for now using `outcome.toTry()`.
4. Once all callers are migrated, remove `toTry()` and the legacy `Try`-based caller code.

---

## 3. Pattern 2 — Raw `CompletableFuture<T>` → `AsyncOutcome<T>`

### 3.1 Before: `CompletableFuture` completing exceptionally on error

```java
import java.util.concurrent.CompletableFuture;

public CompletableFuture<User> loadUserAsync(String id) {
    return CompletableFuture.supplyAsync(() -> {
        if (id == null) throw new IllegalArgumentException("id required");
        return database.load(id);
    });
    // On error: future completes exceptionally — join() throws it wrapped in a CompletionException
}
```

### 3.2 After option A: `AsyncOutcome.of(CompletableFuture<T>)` — default error mapping

Exceptions become `ExceptionalCause` automatically. The `CompletionException` that `supplyAsync` puts
around them is removed first:

```java
import cz.gil.outcome.*;
import java.util.concurrent.CompletableFuture;

public AsyncOutcome<User> loadUserAsync(String id) {
    CompletableFuture<User> cf = CompletableFuture.supplyAsync(() -> {
        if (id == null) throw new IllegalArgumentException("id required");
        return database.load(id);
    });
    return AsyncOutcome.of(cf);
    // CF exception → ExceptionalCause wrapping the original Throwable
}
```

### 3.3 After option B: `AsyncOutcome.of(cf, errorMapper)` — custom typed errors

Use a `Function<Throwable, Cause>` to produce domain-specific `Cause` values. It receives the original
exception, without the `CompletionException` around it:

```java
import cz.gil.outcome.*;
import java.util.concurrent.CompletableFuture;

public AsyncOutcome<User> loadUserAsync(String id) {
    CompletableFuture<User> cf = CompletableFuture.supplyAsync(() -> database.load(id));

    return AsyncOutcome.of(cf, ex -> {
        if (ex instanceof NotFoundException nfe) {
            return new UserNotFound(nfe.getId());  // typed domain Cause
        }
        return Cause.of(ex);                       // fallback: ExceptionalCause
    });
}
```

### 3.4 New async production: `AsyncOutcome.supply(supplier, executor)`

For new code that runs a supplier asynchronously — always requires an explicit `Executor`:

```java
import cz.gil.outcome.*;
import java.util.concurrent.ForkJoinPool;

AsyncOutcome<User> ao = AsyncOutcome.supply(
    () -> database.load("u-1"),        // may throw a checked exception — exceptions → ExceptionalCause
    ForkJoinPool.commonPool()          // explicit Executor required
);
```

### 3.5 Backward compatibility: `ao.toCompletionStage()`

Existing callers that consume `CompletionStage<T>` keep working unchanged:

```java
import cz.gil.outcome.*;
import java.util.concurrent.CompletionStage;

AsyncOutcome<User> ao = loadUserAsync("u-1");

// For callers that expect CompletionStage<User>:
CompletionStage<User> stage = ao.toCompletionStage();
// Failure is an exceptional completion with a CauseException, which carries the Cause

// For callers that want the full lossless result:
java.util.concurrent.CompletableFuture<Outcome<User>> raw = ao.toCompletableFuture();
```

### 3.6 Note on `toCompletionStage()` location

`toCompletionStage()` is on `AsyncOutcome`, **not** on `Outcome`. Sync `Outcome` has no
`toCompletionStage()` method. If you need one from a sync `Outcome`, lift it first:

```java
import cz.gil.outcome.*;
import java.util.concurrent.CompletionStage;

Outcome<User> syncOutcome = Outcome.success(new User("u-1", "Alice"));

// ❌ WRONG — Outcome has no toCompletionStage()
// CompletionStage<User> stage = syncOutcome.toCompletionStage();

// ✅ CORRECT — lift to async first
CompletionStage<User> stage = syncOutcome.toAsync().toCompletionStage();
```

---

## 4. Pattern 3 — `CompletableFuture<Either<Cause,T>>` → `AsyncOutcome<T>`

This is the most common Vavr-based async pattern. The `Either` already carries structured errors,
so the migration focuses on unwrapping it.

### 4.1 Before: `CompletableFuture<Either<Cause, User>>`

```java
import cz.gil.outcome.*;
import io.vavr.control.Either;
import java.util.concurrent.CompletableFuture;

public CompletableFuture<Either<Cause, User>> findUserAsync(String id) {
    return CompletableFuture.supplyAsync(() -> {
        User user = database.load(id);
        if (user == null) return Either.left(Cause.of("user not found: " + id));
        return Either.right(user);
    });
}
```

### 4.2 After: flatten with `AsyncOutcome.of(cf).flatMap(...)`

```java
import cz.gil.outcome.*;
import io.vavr.control.Either;
import java.util.concurrent.CompletableFuture;

public AsyncOutcome<User> findUserAsync(String id) {
    CompletableFuture<Either<Cause, User>> cf = CompletableFuture.supplyAsync(() -> {
        User user = database.load(id);
        if (user == null) return Either.left(Cause.of("user not found: " + id));
        return Either.right(user);
    });

    // Wrap the CF, then flatten the Either inside
    return AsyncOutcome.of(cf)
        .flatMap(either -> Outcome.fromEither(either));
}
```

### 4.3 Alternative: `AsyncOutcome.supplyOutcome(supplier, executor)`

If the body is synchronous and returns `Outcome<T>`, use `supplyOutcome` to run it on an executor:

```java
import cz.gil.outcome.*;
import java.util.concurrent.ForkJoinPool;

// This sync method returns Outcome<User>
public Outcome<User> findUserSync(String id) {
    User user = database.load(id);
    if (user == null) return Outcome.failure(Cause.of("user not found: " + id));
    return Outcome.success(user);
}

// Lift it to run asynchronously
AsyncOutcome<User> ao = AsyncOutcome.supplyOutcome(
    () -> findUserSync("u-1"),          // returns Outcome<User>; may throw a checked exception
    ForkJoinPool.commonPool()
);
```

### 4.4 Backward compatibility: callers expecting `Either`

```java
import cz.gil.outcome.*;
import io.vavr.control.Either;

AsyncOutcome<User> ao = findUserAsync("u-1");

// Blocking: get the Either back for legacy callers
Either<Cause, User> either = ao.join().toEither();
```

### 4.5 Constraint: `fromEither` requires `Either<? extends Cause, ? extends T>`

`Outcome.fromEither` only accepts `Either` whose left type **extends** `Cause`:

```java
import cz.gil.outcome.*;
import io.vavr.control.Either;

// ✅ works — left type IS Cause
Either<Cause, User> e = Either.left(Cause.of("not found"));
Outcome<User> o = Outcome.fromEither(e);

// ❌ DOES NOT COMPILE — String is not Cause
// Either<String, User> bad = Either.left("error");
// Outcome<User> o2 = Outcome.fromEither(bad);

// ✅ fix: convert the left type first
Either<String, User> bad = Either.left("error");
Outcome<User> o2 = Outcome.fromEither(bad.mapLeft(Cause::of));
```

---

## 5. Incremental Migration Strategy

The guiding principle: **keep the external shape of your API stable; convert at the boundary**.
This means legacy callers never have to change unless you are explicitly migrating them too.

### 5.1 The boundary pattern

```
[Legacy Caller] → [Boundary: convert via toTry() / toCompletionStage()] → [New Outcome-based code]
```

Introduce a thin conversion layer at the entry and exit points of each method you migrate:

- **Entry:** `Outcome.fromTry(...)`, `Outcome.fromEither(...)`, `AsyncOutcome.of(cf)`
- **Exit:** `outcome.toTry()`, `outcome.toEither()`, `ao.toCompletionStage()`

Once all callers of a method have been migrated to consume `Outcome` or `AsyncOutcome` directly,
remove the boundary conversions.

### 5.2 Complete example: migrating one service method end-to-end

**Starting point — everything uses `Try` and raw `CompletableFuture`:**

```java
import io.vavr.control.Try;
import java.util.concurrent.CompletableFuture;

public class UserService {

    // Layer 1: repository (sync, returns Try)
    public Try<User> findUser(String id) {
        return Try.of(() -> database.load(id));
    }

    // Layer 2: service (sync, returns Try)
    public Try<UserDto> getUser(String id) {
        return findUser(id).map(UserDto::from);
    }

    // Layer 3: async wrapper (returns CompletableFuture)
    public CompletableFuture<UserDto> getUserAsync(String id) {
        return CompletableFuture.supplyAsync(() ->
            getUser(id).getOrElseThrow(ex -> new RuntimeException(ex)));
    }
}
```

**Step 1 — migrate Layer 2 (`getUser`) while keeping backward compat:**

```java
import cz.gil.outcome.*;
import io.vavr.control.Try;
import java.util.concurrent.CompletableFuture;

public class UserService {

    public Try<User> findUser(String id) {               // unchanged
        return Try.of(() -> database.load(id));
    }

    // Migrated to Outcome — convert at entry and exit
    public Outcome<UserDto> getUser(String id) {
        return Outcome.fromTry(findUser(id))             // entry: Try → Outcome
                      .map(UserDto::from);
    }

    // Legacy callers still work — exit: Outcome → Try
    public Try<UserDto> getUserAsTry(String id) {
        return getUser(id).toTry();
    }

    public CompletableFuture<UserDto> getUserAsync(String id) { // adapted — still returns CF
        return CompletableFuture.supplyAsync(() ->
            getUser(id).get());                              // get() throws on failure
    }
}
```

**Step 2 — migrate Layer 3 (`getUserAsync`) to `AsyncOutcome`:**

```java
import cz.gil.outcome.*;
import io.vavr.control.Try;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ForkJoinPool;

public class UserService {

    public Try<User> findUser(String id) {               // unchanged
        return Try.of(() -> database.load(id));
    }

    public Outcome<UserDto> getUser(String id) {         // from Step 1
        return Outcome.fromTry(findUser(id)).map(UserDto::from);
    }

    // Migrated to AsyncOutcome
    public AsyncOutcome<UserDto> getUserAsync(String id) {
        return AsyncOutcome.supplyOutcome(
            () -> getUser(id),                           // runs getUser on given executor
            ForkJoinPool.commonPool()
        );
    }

    // Legacy callers expecting CompletionStage<UserDto> still work
    public CompletionStage<UserDto> getUserAsStage(String id) {
        return getUserAsync(id).toCompletionStage();     // exit: AsyncOutcome → CompletionStage
    }
}
```

**Step 3 — once all callers migrated, remove legacy bridges:**

```java
import cz.gil.outcome.*;
import java.util.concurrent.ForkJoinPool;

public class UserService {

    private Outcome<User> findUser(String id) {          // repository also migrated
        return Outcome.of(() -> database.load(id));
    }

    public Outcome<UserDto> getUser(String id) {
        return findUser(id).map(UserDto::from);
    }

    public AsyncOutcome<UserDto> getUserAsync(String id) {
        return AsyncOutcome.supplyOutcome(
            () -> getUser(id),
            ForkJoinPool.commonPool()
        );
    }
}
```

### 5.3 Migration checklist

**Migrating a single method:**
- [ ] Identify the method's return type (`Try<T>`, `Either<E,T>`, `CompletableFuture<T>`)
- [ ] Choose the right factory: `fromTry`, `fromEither`, `AsyncOutcome.of`, `AsyncOutcome.supply`
- [ ] Add boundary converters (`toTry()`, `toEither()`, `toCompletionStage()`) for existing callers
- [ ] Replace the method body using Outcome combinators (`map`, `flatMap`, `recover`)
- [ ] Update the method signature to return `Outcome<T>` or `AsyncOutcome<T>`

**Migrating a class:**
- [ ] Start with leaf methods (no outbound calls to other methods in the class)
- [ ] Work inward — migrate methods whose dependencies are already `Outcome`-based
- [ ] Remove `toTry()` / `toEither()` boundary converters as callers are updated
- [ ] Update tests: replace `Try`/`Either` assertions with `Outcome` assertions

**Migrating a module:**
- [ ] Map the module's public API surface (return types exposed to other modules)
- [ ] Decide: expose `Outcome`/`AsyncOutcome` in the public API, or keep legacy types at the boundary
- [ ] Migrate internal implementation first; keep public API stable during migration
- [ ] Remove legacy boundary converters only after all consuming modules are migrated

---

## 6. From CompletableFuture

This section maps the methods of `CompletableFuture` to `AsyncOutcome`. The main difference: a failure is
a value. It carries a `Cause` instead of an exception, and `join()` returns it instead of throwing.

### 6.1 Method by method

| `CompletableFuture` | `AsyncOutcome` | What changes |
|---------------------|----------------|--------------|
| `completedFuture(v)` | `AsyncOutcome.success(v)` | |
| `failedFuture(ex)` | `AsyncOutcome.failure(Cause.of(ex))` | the failure is a `Cause`; `Cause.of("text")` needs no exception |
| `new CompletableFuture<>()`, then `complete(v)` / `completeExceptionally(ex)` | `AsyncOutcome.promise()`, then `succeed(v)` / `fail(cause)` | the consumer gets `promise.outcome()` and cannot complete it |
| `supplyAsync(supplier, executor)` | `AsyncOutcome.supply(supplier, executor)` | the executor is always explicit; a rejected task is a `Failure`, not an exception; the supplier may throw a checked exception |
| `thenApply(fn)` | `map(fn)` | `fn` may throw a checked exception |
| `thenCompose(fn)` | `flatMapAsync(fn)` | `fn` returns an `AsyncOutcome`; use `mapAsync(fn)` while it still returns a `CompletableFuture` |
| `exceptionally(fn)` | `recover(fn)` | `fn` receives a `Cause`, not a `CompletionException` |
| `handle(fn)` | `fold(onFailure, onSuccess)` | two functions instead of a null check |
| `whenComplete(action)` | `tap(onSuccess, onFailure)` | if the action throws on a failure, both causes are kept, the original one first |
| `thenAccept(action)` | `peek(action)` | the value stays available for the next step |
| `allOf(a, b)` | `zip(a, b)`, `sequence(list)` | typed values; completes at the first failure. To wait for all, use `zipAccumulating` or `sequenceAccumulating` |
| `anyOf(a, b)` | `any(a, b)` | typed value; `firstSuccess(a, b)` ignores failures while another input can succeed |
| `applyToEither(timeoutFuture, fn)`, `orTimeout(…)` | `timeout(duration, cause)` | you choose the `Cause` of the timeout |
| `join()` | `join()`, `join(duration)` | returns an `Outcome`, never throws |
| `cancel(true)` | none | cancellation is not propagated, see [6.4](#64-cancellation) |

Every instance method that takes a function has a second form with a trailing `Executor`, the counterpart of the
`…Async(fn, executor)` methods. If your function is in a variable of a JDK type, pass it as `f::apply` or
`s::get`, see [the guide](guide.md#22-transformations).

### 6.2 A pipeline before and after

Before:

```java
import java.util.concurrent.*;

CompletableFuture<String> greeting = CompletableFuture
    .supplyAsync(() -> database.load("u-1"), executor)
    .thenApply(user -> "Hello, " + user.name())
    .orTimeout(2, TimeUnit.SECONDS)
    .exceptionally(ex -> {
        Throwable actual = ex instanceof CompletionException ? ex.getCause() : ex;
        return "Error: " + actual.getMessage();
    });
```

After:

```java
import cz.gil.outcome.*;
import java.time.Duration;

AsyncOutcome<String> greeting = AsyncOutcome
    .supply(() -> database.load("u-1"), executor)
    .map(user -> "Hello, " + user.name())
    .timeout(Duration.ofSeconds(2), Cause.of("database too slow"))
    .recover(cause -> "Error: " + cause.message());
```

> **Threads after a timeout:** When the timeout fires, it completes the result on the JDK's delay-scheduler
> thread. Later steps without an executor, `recover` in this example, may run on that thread. Give them an
> executor if they take long or block.

A hand-written timeout with a race goes away:

```java
import java.util.concurrent.*;

CompletableFuture<User> loaded = CompletableFuture.supplyAsync(() -> database.load("u-1"), executor);

// Before: a second future that fails later, and a race of the two
CompletableFuture<User> timeoutFuture = new CompletableFuture<>();
scheduler.schedule(
    () -> timeoutFuture.completeExceptionally(new TimeoutException("too slow")), 2, TimeUnit.SECONDS);
CompletableFuture<User> before = loaded.applyToEither(timeoutFuture, user -> user);
```

```java
import cz.gil.outcome.*;
import java.time.Duration;
import java.util.concurrent.*;

CompletableFuture<User> loaded = CompletableFuture.supplyAsync(() -> database.load("u-1"), executor);

// After
AsyncOutcome<User> after = AsyncOutcome.of(loaded)
    .timeout(Duration.ofSeconds(2), Cause.of("too slow"));
```

### 6.3 A future completed by hand

Before:

```java
import java.util.concurrent.CompletableFuture;

CompletableFuture<String> send(String request) {
    CompletableFuture<String> future = new CompletableFuture<>();
    client.send(request, future::complete, future::completeExceptionally);
    return future;
}
```

After:

```java
import cz.gil.outcome.*;

AsyncOutcome<String> send(String request) {
    AsyncOutcome.Promise<String> promise = AsyncOutcome.promise();
    client.send(request, promise::succeed, error -> promise.fail(Cause.of(error)));
    return promise.outcome();
}
```

`succeed` and `fail` return `true` for the first completion. Later calls return `false` and change nothing.

### 6.4 Cancellation

`AsyncOutcome` has no `cancel` and does not propagate a cancellation to its source. After a `timeout`, or
when a fail-fast `zip` already has its result, the source keeps running. Keep a reference to the source and
cancel it yourself:

```java
import cz.gil.outcome.*;
import java.time.Duration;
import java.util.concurrent.*;

CompletableFuture<User> source = CompletableFuture.supplyAsync(() -> database.load("u-1"), executor);

AsyncOutcome<User> user = AsyncOutcome.of(source)
    .timeout(Duration.ofSeconds(2), Cause.of("too slow"))
    .peekCause(cause -> source.cancel(true)); // no effect if the source has already completed
```

A `CompletableFuture` never interrupts the task that computes it: `cancel` only completes the future. To
stop the work itself, use what the API behind it offers, for example `Future.cancel(true)` of a task
submitted to an `ExecutorService`. The futures of `java.net.http.HttpClient` are a subclass whose `cancel` may
abort the request; cancel the future you got from the client, because a copy from `toCompletableFuture()` or a
stage from `toCompletionStage()` does not reach it.

A source that somebody else cancels is a `Failure` whose `exception()` is the `CancellationException`.

---

## Where to Go Next

- [Comprehensive Guide](guide.md) — full API reference for `Outcome`, `AsyncOutcome`, `Cause`, and combinators
- [Tutorial](tutorial.md) — step-by-step walkthrough building a User Service from scratch with Outcome
- [README](../README.md) — quick-start and Maven coordinates
