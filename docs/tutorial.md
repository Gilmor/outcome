# Outcome — Step-by-Step Tutorial

This tutorial walks you through building a small **User Service** with the Outcome library.
Each step introduces a new concept and builds on the previous one, so you can learn by doing
rather than just reading reference material.

**Who this is for:** Java developers who know checked exceptions and `CompletableFuture` but
are new to functional error handling.

**Companion:** The [Comprehensive Guide](guide.md) is the API reference — use it for method
signatures and edge cases. This tutorial focuses on *why* and *how*, not exhaustive coverage.

**Import:** All types live in a single package. Add this line once at the top of your file:

```java
import cz.gil.outcome.*;
```

For the Vavr and JDK types used in later steps (`List`, `Map` and `Set` are those of `java.util`):

```java
import io.vavr.Tuple2;
import io.vavr.Tuple3;
import io.vavr.collection.Seq;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.*;
```

---

## What We'll Build

A simplified **User Service** that:
1. Defines a typed domain error hierarchy (`UserError`)
2. Performs sync operations using `Outcome<T>`
3. Handles and transforms errors with `recover`, `recoverWith`, and `fold`
4. Runs async operations using `AsyncOutcome<T>`
5. Combines results with fail-fast and accumulating combinators
6. Applies production patterns: logging, Vavr interop, CompletionStage interop

All steps share the same domain types, introduced below. You will not re-introduce them in
later steps — just extend them.

---

## Domain Types

These types are used throughout the tutorial. Define them once:

```java
// Value objects
record UserId(String value) {}
record User(UserId id, String name, String email) {}

// Custom Cause hierarchy — Step 1 explains how this works
sealed interface UserError extends Cause
    permits UserNotFound, EmailTaken, InvalidInput {}

record UserNotFound(String userId) implements UserError {
    public String message() { return "User not found: " + userId; }
}
record EmailTaken(String email) implements UserError {
    public String message() { return "Email already taken: " + email; }
}
record InvalidInput(String field) implements UserError {
    public String message() { return "Invalid input for field: " + field; }
}
```

---

## Step 1 — Define a Custom `Cause` Sealed Hierarchy

**What we'll learn:** How to model domain-specific errors as typed `Cause` implementations,
and how to match on them exhaustively.

`Cause` is a plain interface — not sealed — so you can extend it with your own hierarchy.
The most powerful pattern is a `sealed interface` that declares all its variants upfront —
exactly like the `UserError` hierarchy defined in Domain Types above.

### Pattern Matching on Variants

Use `instanceof` pattern matching or a `switch` expression to handle each variant:

```java
Cause cause = new UserNotFound("u-42");

// instanceof pattern matching
if (cause instanceof UserNotFound e) {
    System.out.println("Missing user: " + e.userId()); // "Missing user: u-42"
}
```

With Java 21 and later, a `switch` expression handles all variants at once:

<!-- doc-example: skip pattern matching for switch needs Java 21 -->
```java
// always include a default branch because Cause is extensible
String msg = switch (cause) {
    case UserNotFound e  -> "User not found: " + e.userId();
    case EmailTaken e    -> "Email taken: " + e.email();
    case InvalidInput e  -> "Invalid field: " + e.field();
    default              -> cause.message();   // required: Cause hierarchy may extend further
};
System.out.println(msg); // "User not found: u-42"
```

> **Why `default`?** Although `UserError` is `sealed`, the `Cause` interface itself is open.
> Other code could implement `Cause` and you may receive a non-`UserError` value.
> The `default` branch handles that safely.

**What just happened:** You modeled your domain's failure space as a closed type hierarchy.
Every error is a first-class value with data attached — no stringly-typed exception messages.
Outcome carries these values through pipelines without unwrapping them until you choose to.

---

## Step 2 — Sync Operations with `Outcome`

**What we'll learn:** How to create `Outcome` values, and how to chain them with `map` and `flatMap`.

### Factories

```java
// success — wraps a value
Outcome<User> found = Outcome.success(new User(new UserId("u-1"), "Alice", "alice@example.com"));

// failure — wraps a Cause
Outcome<User> notFound = Outcome.failure(new UserNotFound("u-99"));

// of — catches checked exceptions (and most Throwables) from a supplier
Outcome<User> fromDb = Outcome.of(() -> database.findById("u-1"));
// If the supplier throws, the exception is captured as an ExceptionalCause.
// Fatal throwables (OutOfMemoryError, StackOverflowError, InterruptedException, etc.) are re-thrown.
```

### Simulated service methods

```java
// Simulated database
Map<String, User> db = Map.of(
    "u-1", new User(new UserId("u-1"), "Alice", "alice@example.com")
);
Set<String> takenEmails = Set.of("bob@example.com");

Outcome<User> findUser(UserId id) {
    User u = db.get(id.value());
    return u != null
        ? Outcome.success(u)
        : Outcome.failure(new UserNotFound(id.value()));
}

Outcome<User> updateEmail(User user, String newEmail) {
    if (newEmail == null || newEmail.isBlank()) {
        return Outcome.failure(new InvalidInput("email"));
    }
    if (takenEmails.contains(newEmail)) {
        return Outcome.failure(new EmailTaken(newEmail));
    }
    return Outcome.success(new User(user.id(), user.name(), newEmail));
}
```

### Chaining with `map` and `flatMap`

```java
// map — transform the value inside a Success, pass Failure through unchanged
Outcome<String> name = findUser(new UserId("u-1"))
    .map(User::name);                // "Alice"  (Success case)

Outcome<String> missing = findUser(new UserId("u-99"))
    .map(User::name);                // Failure(UserNotFound("u-99"))  unchanged

// flatMap — chain operations that each return Outcome (avoids Outcome<Outcome<T>>)
Outcome<User> updated = findUser(new UserId("u-1"))
    .flatMap(user -> updateEmail(user, "alice2@example.com"));
// Success(User{id=u-1, name=Alice, email=alice2@example.com})

Outcome<User> emailTaken = findUser(new UserId("u-1"))
    .flatMap(user -> updateEmail(user, "bob@example.com"));
// Failure(EmailTaken("bob@example.com"))
```

### Filtering

```java
// filter — turn a success into a failure if the predicate is false
Outcome<User> validEmail = findUser(new UserId("u-1"))
    .filter(u -> u.email().contains("@"), () -> new InvalidInput("email"));
// Success — email contains "@"

Outcome<User> rejectedName = findUser(new UserId("u-1"))
    .filter(u -> !u.name().isBlank(), () -> new InvalidInput("name"));
// Success — name is not blank

Outcome<User> rejected = Outcome.success(new User(new UserId("u-2"), "", "x@y.com"))
    .filter(u -> !u.name().isBlank(), () -> new InvalidInput("name"));
// Failure(InvalidInput("name"))
```

### Inspection

```java
Outcome<User> result = findUser(new UserId("u-1"));

result.isSuccess();  // true
result.isFailure();  // false

// Pattern matching on the sealed Outcome type
if (result instanceof Outcome.Success<User> s) {
    System.out.println("Got: " + s.value().name());
}
if (result instanceof Outcome.Failure<User> f) {
    System.out.println("Error: " + f.cause().message());
}

// Only the cause is of interest: causeOption() is Some(cause) on Failure, None on Success
String problem = result.causeOption().map(Cause::message).getOrElse("no problem");
```

**What just happened:** You created a pipeline that reads like prose: find the user, then update
the email, then filter out blank names. Every step is just a function — no try/catch needed.
Failures short-circuit the chain automatically; you only deal with errors when you choose to.

---

## Step 3 — Error Handling with `recover`, `recoverWith`, and `fold`

**What we'll learn:** How to handle failures by providing fallbacks, alternative operations, and
terminal transformations.

### `recover` — provide a default value

```java
// Return a guest user when the real user is not found
User guest = new User(new UserId("guest"), "Guest", "");

User result = findUser(new UserId("u-99"))
    .recover(cause -> guest)
    .get();                  // Safe to call .get() here — recover ensures Success
// result = User{id=guest, name=Guest, email=}

// recover on a Success is a no-op — the cause function is never called
User alice = findUser(new UserId("u-1"))
    .recover(cause -> guest)
    .get();
// alice = User{id=u-1, name=Alice, email=alice@example.com}
```

### `recoverWith` — attempt an alternative operation

```java
// Try a fallback data source when the primary is unavailable
Outcome<User> primary = findUser(new UserId("u-99")); // Failure
UserId fallbackId = new UserId("u-99");
Outcome<User> withFallback = primary.recoverWith(cause ->
    Outcome.of(() -> cache.findById(fallbackId.value())));
// If cache also fails, the result is the cache failure
```

### `fold` — transform to a different type

```java
// Both branches must produce the same type R; fold returns the R itself
String message = findUser(new UserId("u-1"))
    .fold(
        cause -> "Error: " + cause.message(),   // failure branch → R
        user  -> "Hello, " + user.name()         // success branch → R
    );
// message = "Hello, Alice"

// Failure case
String errorMessage = findUser(new UserId("u-99"))
    .fold(
        cause -> "Error: " + cause.message(),
        user  -> "Hello, " + user.name()
    );
// errorMessage = "Error: User not found: u-99"
```

> **Important:** `fold` leaves the `Outcome` world. An exception thrown by one of its functions is not
> captured, it propagates to the caller.

### `peek`, `peekCause`, `tap` — side effects without changing the value

```java
// peek — called only for Success, value flows through unchanged
Outcome<User> logged = findUser(new UserId("u-1"))
    .peek(user -> logger.info("Found user: {}", user.name()));
// "Found user: Alice" is logged; logged is still Success(alice)

// peekCause — called only for Failure, cause flows through unchanged
Outcome<User> tracedFailure = findUser(new UserId("u-99"))
    .peekCause(cause -> logger.warn("User lookup failed: {}", cause.message()));
// Warning is logged; result is still Failure(UserNotFound("u-99"))

// tap — called for both Success and Failure (takes two handlers: one for value, one for cause)
Outcome<User> any = findUser(new UserId("u-1"))
    .tap(
        user  -> logger.info("Found: {}", user.name()),
        cause -> logger.warn("Failed: {}", cause.message())
    );
```

**What just happened:** You added error handling to the pipeline without cluttering it with
try/catch blocks. `recover` and `recoverWith` let failures become successes when you have
a reasonable alternative. `fold` is the "exit point" that collapses both paths into a single
value. `peek`/`peekCause`/`tap` are observation — they change the result only if your action throws:
a success becomes a failure, and a failure keeps its original cause and adds the thrown exception.

---

## Step 4 — Async Pipelines with `AsyncOutcome`

**What we'll learn:** How to build async pipelines with `AsyncOutcome`, chain transformations,
add timeouts, and block for results when needed.

### Factories

```java
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.Executors;

// supply — run a blocking call on an executor (explicit Executor is REQUIRED)
// There is NO AsyncOutcome.supply(supplier) without an executor — always provide one.
AsyncOutcome<User> fetchAsync = AsyncOutcome.supply(
    () -> fetchUserFromRemote("u-1"),   // may block; an exception becomes a Failure
    ForkJoinPool.commonPool()           // required: executor for the async work
);

// of — wrap an existing CompletableFuture
CompletableFuture<User> future = remoteService.getUser("u-1");
AsyncOutcome<User> fromFuture = AsyncOutcome.of(future);

// success / failure — already-resolved values
AsyncOutcome<User> immediate = AsyncOutcome.success(
    new User(new UserId("u-1"), "Alice", "alice@example.com"));
AsyncOutcome<User> failed    = AsyncOutcome.failure(new UserNotFound("u-99"));

// promise — completed by hand, for APIs that report through a callback
AsyncOutcome.Promise<User> promise = AsyncOutcome.promise();
remoteService.getUserWithCallback("u-1",
    user -> promise.succeed(user),
    error -> promise.fail(Cause.of(error)));
AsyncOutcome<User> fromCallback = promise.outcome();
```

### Chaining

```java
ExecutorService executor = Executors.newCachedThreadPool();

AsyncOutcome<String> pipeline = AsyncOutcome.supply(() -> fetchUserFromRemote("u-1"), executor)
    .map(User::email)                                        // transform value
    .flatMapAsync(email -> AsyncOutcome.supply(              // chain another async op
        () -> lookupProfile(email), executor))
    .map(profile -> profile.displayName())
    .recover(cause -> "Unknown");                            // fallback on any failure

// Blocking completion — join() never throws; returns Outcome<T>
Outcome<String> result = pipeline.join();
String text = result.fold(cause -> "Failed: " + cause.message(), name -> name);
System.out.println(text);
```

The name of an operation follows from what your function returns. `flatMap` and `recoverWith` take a
function returning an `Outcome`. `flatMapAsync` and `recoverWithAsync` take one returning an
`AsyncOutcome`; `mapAsync` and `recoverAsync` one returning a `CompletableFuture`.

### Timeout

```java
// timeout is NON-CANCELLING: if the underlying computation finishes before the timeout fires,
// the computation result is preserved. If it times out first, the Cause is returned.
AsyncOutcome<User> withTimeout = AsyncOutcome.supply(() -> slowFetch("u-1"), executor)
    .timeout(Duration.ofSeconds(2), Cause.of("User service timeout"));

Outcome<User> timedResult = withTimeout.join();
// Success(user), Failure(SimpleCause("User service timeout")) or the failure of slowFetch itself
```

> When the timeout fires, later steps without an executor may run on the JDK's shared delay-scheduler
> thread. Pass an executor to a later step that takes long or blocks.

### `join` — blocking completion

```java
// join() — waits indefinitely, returns Outcome<T> (never throws)
Outcome<User> blocking = fetchAsync.join();

// join(Duration) — waits up to the given duration
Outcome<User> bounded = fetchAsync.join(Duration.ofSeconds(5));
// If the timeout fires before completion: Failure(SimpleCause("Timeout after PT5S"))
```

### `fold` on `AsyncOutcome`

```java
// AsyncOutcome.fold returns AsyncOutcome<R>, not R: the result is not known yet.
// An exception thrown by one of its functions is captured as a Failure.
AsyncOutcome<String> folded = fetchAsync.fold(
    cause -> "Error: " + cause.message(),
    user  -> "Hello, " + user.name()
);
String value = folded.join().get();
// "Hello, Alice" or "Error: User not found: u-1"
```

**What just happened:** You built an async pipeline with the same combinators you know from
`Outcome`. The key difference is that every operation returns without waiting for the result — the
computation runs in the background. A step runs on the thread that completed the previous one, unless
you give it an executor. `join()` is the exit point that blocks until the result is ready. The explicit `Executor` requirement in `supply()` is intentional:
it prevents accidental work on the wrong thread pool.

---

## Step 5 — Combinators

**What we'll learn:** How to combine multiple `Outcome` values, both fail-fast (stop at first error)
and accumulating (collect all errors).

### Fail-Fast: `zip`

```java
// zip — Success only if BOTH succeed; first failure wins
Outcome<User> user    = findUser(new UserId("u-1"));
Outcome<User> profile = findUser(new UserId("u-2"));  // another user as stand-in for profile

Outcome<Tuple2<User, User>> pair = Outcome.zip(user, profile);
// Success(Tuple2(alice, anotherUser)) if both succeed
// Failure(UserNotFound(...)) if either fails — first failure wins
```

### Fail-Fast: `sequence` and `traverse`

```java
List<UserId> ids = List.of(new UserId("u-1"), new UserId("u-2"));

// sequence — from Iterable<Outcome<T>> to Outcome<Seq<T>>
List<Outcome<User>> results = ids.stream()
    .map(id -> findUser(id))
    .toList();
Outcome<Seq<User>> all = Outcome.sequence(results);
// Success(Seq[alice, bob]) if all succeed
// Failure(first error) if any fail

// traverse — map-then-sequence in one call
Outcome<Seq<User>> traversed =
    Outcome.traverse(ids, id -> findUser(id));
// Same result as sequence above, but it stops calling findUser at the first failure
```

`AsyncOutcome` has the same `zip`, `sequence` and `traverse`. They complete as soon as one input fails,
without waiting for the rest. The other inputs keep running; nothing is cancelled.

### Accumulating: `zipAccumulating`

```java
// Collect ALL validation errors instead of stopping at the first
Outcome<String>  nameResult  = validateName("Alice");   // Success
Outcome<String>  emailResult = validateEmail("bad");    // Failure(InvalidInput("email"))
Outcome<Integer> ageResult   = validateAge(-1);         // Failure(InvalidInput("age"))

Outcome<Tuple2<String, String>> nameEmail =
    Outcome.zipAccumulating(nameResult, emailResult);
// Failure(InvalidInput("email"))  — a single error is not wrapped

// 2 to 8 values:
Outcome<Tuple3<String, String, Integer>> allValidated =
    Outcome.zipAccumulating(nameResult, emailResult, ageResult);
// Failure(CompositeCause[InvalidInput("email"), InvalidInput("age")])  ← ALL errors
```

> **`CompositeCause` note:** `Cause.all(c1, c2)` flattens nested `CompositeCause` instances
> and unwraps single-element wrappers (i.e., `Cause.all(singleCause)` returns `singleCause`).

### Accumulating: `sequenceAccumulating` and `traverseAccumulating`

```java
List<Outcome<User>> mixedResults = List.of(
    findUser(new UserId("u-1")),    // Success
    findUser(new UserId("u-99")),   // Failure(UserNotFound)
    findUser(new UserId("u-100"))   // Failure(UserNotFound)
);

// sequenceAccumulating — collects ALL failures
Outcome<Seq<User>> accum = Outcome.sequenceAccumulating(mixedResults);
// Failure(CompositeCause[UserNotFound("u-99"), UserNotFound("u-100")])

// traverseAccumulating — map-then-sequenceAccumulating in one call
Outcome<Seq<User>> traversedAccum =
    Outcome.traverseAccumulating(ids, id -> findUser(id));
```

### Race: `AsyncOutcome.firstSuccess`

```java
AsyncOutcome<User> primary  = AsyncOutcome.supply(() -> fetchFromPrimary("u-1"),  executor);
AsyncOutcome<User> replica  = AsyncOutcome.supply(() -> fetchFromReplica("u-1"),  executor);

AsyncOutcome<User> first = AsyncOutcome.firstSuccess(primary, replica);
// Resolves with the FIRST one that succeeds.
// If ALL fail, resolves with a CompositeCause of ALL failures (not just the last).
Outcome<User> winner = first.join();
```

> **All-fail behavior:** If every `AsyncOutcome` argument fails, `firstSuccess` resolves with
> a `CompositeCause` aggregating all individual failures, in the order of the arguments.

**What just happened:** You chose between two error-handling philosophies — fail-fast (stop at
the first problem) and accumulating (gather all problems before reporting). Use fail-fast for
pipelines where later steps depend on earlier ones. Use accumulating for independent validations
where you want to show the user all errors at once.

---

## Step 6 — Production Patterns

**What we'll learn:** Logging, Vavr interop, and CompletionStage integration.

### Logging

The library itself does not log. Add logging where it means something to your application, with `peek`,
`peekCause` or `tap` and the logger you already use:

```java
findUser(new UserId("u-1"))
    .peek(user -> logger.info("user.found id={}", user.id().value()))
    .peekCause(cause -> logger.warn("user.not_found cause={}", cause.message()));
```

### Vavr Interop

`Outcome<T>` extends Vavr's `Value<T>`, so all Vavr conversions work out of the box:

```java
import io.vavr.control.Either;
import io.vavr.control.Option;

Outcome<User> outcome = findUser(new UserId("u-1"));

// toEither() — Left(cause) for Failure, Right(value) for Success
// Note: toEither() is overridden in Outcome to preserve the Cause type
Either<Cause, User> either = outcome.toEither();
either.fold(
    cause -> "Error: " + cause.message(),
    user  -> "Found: " + user.name()
);

// Outcome.fromEither — wrap an Either back into an Outcome
Outcome<User> fromEither = Outcome.fromEither(either);

// toOption() — Some(value) for Success, None for Failure
// Note: toOption() is inherited from Vavr's Value<T> default
Option<User> option = outcome.toOption();
option.map(User::name).getOrElse("unknown");
```

### CompletionStage Interop

`toCompletionStage()` and `toCompletableFuture()` live on `AsyncOutcome`, not on `Outcome`.
To bridge a sync `Outcome` into the async world, use `toAsync()` first:

```java
// Bridge sync Outcome to CompletionStage via toAsync()
Outcome<User> syncResult = findUser(new UserId("u-1"));
CompletionStage<User> cs = syncResult.toAsync().toCompletionStage();

// toCompletionStage() — unwraps the Outcome: completes normally on Success,
// exceptionally with a CauseException (carrying the Cause) on Failure.
// Use this for Spring WebFlux, reactive pipelines, or any framework expecting CompletionStage.
AsyncOutcome<User> async = AsyncOutcome.supply(() -> fetchUserFromRemote("u-1"), executor);
CompletionStage<User> asyncCs = async.toCompletionStage();

// To handle CauseException in a framework callback (the JDK wraps it in a CompletionException):
asyncCs.toCompletableFuture().exceptionally(ex -> {
    if (ex.getCause() instanceof CauseException ce) {
        Cause cause = ce.cause();          // extract typed Cause
        logger.error("Pipeline failed: {}", cause.message());
    }
    return null;
});

// toCompletableFuture() — lossless: returns CompletableFuture<Outcome<T>>
// Use this when callers are Outcome-aware and want to keep the full Outcome.
CompletableFuture<Outcome<User>> lossless = async.toCompletableFuture();
// Never completes exceptionally by itself — the Outcome is the value of the future.
// It is an independent copy: cancelling it does not affect async.
```

**What just happened:** You wired Outcome into the broader Java ecosystem. `peek` and `peekCause`
connect a pipeline to the logging you already have. Vavr interop means you can pass `Outcome` into
any Vavr-aware utility. CompletionStage interop means you can return results to Spring, Reactor,
or any framework that deals in async stages — bridging the gap between functional pipelines and
imperative frameworks.

---

## Where to Go Next

You've completed the tutorial. Here's what to explore next:

- **[Comprehensive Guide](guide.md)** — full API reference for every method, edge case, and
  overload. The guide also covers `Cause.of(String, Throwable)`, `mapCause`, `toTry()`,
  and `AsyncOutcome.any()`, which were not covered here.
- **[Migration Patterns](migration.md)** — practical recipes for migrating from Vavr's `Try` and
  `Either` and from `CompletableFuture<T>`.
- **[API Cookbook](api-cookbook.md)** — quick reference, one entry per method.
- **[Examples](examples.md)** — end-to-end examples: a validation pipeline, parallel calls, timeout
  with retry, and more.

---

## Quick Reference

| Goal | Sync | Async |
|------|------|-------|
| Create success | `Outcome.success(v)` | `AsyncOutcome.success(v)` |
| Create failure | `Outcome.failure(cause)` | `AsyncOutcome.failure(cause)` |
| Capture a call that may throw | `Outcome.of(() -> ...)` | `AsyncOutcome.supply(() -> ..., exec)` |
| Complete by hand | — | `AsyncOutcome.promise()` |
| Transform value | `.map(fn)` | `.map(fn)`, `.mapAsync(fn)` |
| Chain pipelines | `.flatMap(fn)` | `.flatMap(fn)`, `.flatMapAsync(fn)` |
| Filter with cause | `.filter(pred, () -> cause)` | `.filter(pred, () -> cause)` |
| Transform cause | `.mapCause(fn)` | `.mapCause(fn)` |
| Default on failure | `.recover(fn)` | `.recover(fn)`, `.recoverAsync(fn)` |
| Alternative pipeline | `.recoverWith(fn)` | `.recoverWith(fn)`, `.recoverWithAsync(fn)` |
| Collapse both paths | `.fold(onCause, onValue)` → `R` | `.fold(...)` → `AsyncOutcome<R>` |
| Cause without a cast | `.causeOption()` | `.join().causeOption()` |
| Side effect on success | `.peek(fn)` | `.peek(fn)` |
| Side effect on failure | `.peekCause(fn)` | `.peekCause(fn)` |
| Fail-fast combine two | `Outcome.zip(o1, o2)` | `AsyncOutcome.zip(a1, a2)` |
| Fail-fast combine many | `Outcome.sequence(list)` | `AsyncOutcome.sequence(list)` |
| Accumulate errors | `Outcome.zipAccumulating(o1, o2)` | `AsyncOutcome.zipAccumulating(a1, a2)` |
| First wins (async) | — | `AsyncOutcome.firstSuccess(...)` |
| Block async pipeline | — | `.join()` → `Outcome<T>` |
| Timeout (non-cancel) | — | `.timeout(duration, cause)` |
| Vavr Either | `.toEither()` | — |
| Lift to async | `.toAsync()` | — |
| CompletionStage | — | `.toCompletionStage()` |
| Lossless CF | — | `.toCompletableFuture()` |
