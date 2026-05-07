# API Cookbook

Quick-lookup reference for every public method in the Outcome library. Each entry shows a success path, a failure path, and edge cases where applicable.

**How to use this document:** Find the type and method you need, copy the example, and adapt it. For learning-oriented walkthroughs, see [tutorial.md](tutorial.md). For comprehensive explanations, see [guide.md](guide.md).

**Organization:** Types are ordered by dependency (Cause first, then Outcome, then AsyncOutcome). Within each type, methods follow: factories, transformations, side effects, recovery, terminal, conversions, combinators.

> All examples assume: `import cz.gil.outcome.*;`
>
> Vavr types (`Seq`, `List`, `Either`, `Try`, `Option`, `Tuple`) require `import io.vavr.*;` and `import io.vavr.collection.*;`. When examples use `List.of(...)`, they refer to Vavr's `io.vavr.collection.List` unless stated otherwise. The API methods accept any `Iterable`, so `java.util.List` works too.

---

## Cause

### `of(String)`

Creates a simple text-based cause.

**Success path:**
```java
Cause cause = Cause.of("user not found");
assert cause.message().equals("user not found");
assert cause instanceof Cause.SimpleCause;
```

**Failure path:** *(N/A — factory always succeeds)*

**Edge case — null message:**
```java
Cause.of((String) null); // throws NullPointerException
```

---

### `of(Throwable)`

Creates a cause wrapping an exception. Uses the throwable's message (or class name as fallback).

**Success path:**
```java
Cause cause = Cause.of(new IOException("disk full"));
assert cause.message().equals("disk full");
assert cause instanceof Cause.ExceptionalCause;
```

**Failure path:** *(N/A — factory always succeeds)*

**Edge case — throwable without message:**
```java
Cause cause = Cause.of(new NullPointerException());
assert cause.message().equals("java.lang.NullPointerException");
```

---

### `of(String, Throwable)`

Creates a cause wrapping an exception with a custom message.

**Success path:**
```java
Cause cause = Cause.of("file write failed", new IOException("disk full"));
assert cause.message().equals("file write failed");
Cause.ExceptionalCause ec = (Cause.ExceptionalCause) cause;
assert ec.throwable() instanceof IOException;
```

**Failure path:** *(N/A — factory always succeeds)*

**Edge case — null arguments:**
```java
Cause.of(null, new IOException("x")); // throws NullPointerException
Cause.of("msg", null);                // throws NullPointerException
```

---

### `all(Cause, Cause...)`

Creates a composite cause aggregating multiple causes. Nested composites are flattened.

**Success path:**
```java
Cause composite = Cause.all(Cause.of("a"), Cause.of("b"), Cause.of("c"));
assert composite instanceof CompositeCause;
assert ((CompositeCause) composite).causes().size() == 3;
```

**Failure path:** *(N/A — factory always succeeds)*

**Edge case — single cause returns unwrapped:**
```java
Cause single = Cause.all(Cause.of("only one"));
assert single instanceof Cause.SimpleCause; // not wrapped in CompositeCause
```

**Edge case — nested composites are flattened:**
```java
Cause flat = Cause.all(Cause.of("a"), Cause.all(Cause.of("b"), Cause.of("c")));
assert ((CompositeCause) flat).causes().size() == 3; // [a, b, c]
```

---

### `all(Iterable)`

Creates a composite cause from an iterable of causes.

**Success path:**
```java
List<Cause> errors = List.of(Cause.of("e1"), Cause.of("e2"));
Cause composite = Cause.all(errors);
assert composite instanceof CompositeCause;
```

**Failure path — empty iterable:**
```java
Cause.all(java.util.List.of()); // throws IllegalArgumentException
```

---

### `message()`

Returns the human-readable error message.

**Success path:**
```java
Cause cause = Cause.of("not found");
assert cause.message().equals("not found");
```

**Failure path:** *(N/A — always returns a message)*

---

### `toException()`

Converts a Cause to a CauseException for use in exception-based APIs.

**Success path:**
```java
Cause cause = Cause.of("not found");
CauseException ex = cause.toException();
assert ex.getMessage().equals("not found");
assert ex.cause() == cause;
```

**Failure path:** *(N/A — always succeeds)*

**Edge case — ExceptionalCause preserves throwable chain:**
```java
IOException original = new IOException("disk full");
Cause cause = Cause.of("I/O error", original);
CauseException ex = cause.toException();
assert ex.getCause() == original; // Java exception chain preserved
```

---

### Custom sealed hierarchies

Cause is non-sealed, so you can define domain-specific error types.

**Success path:**
```java
sealed interface PaymentError extends Cause {
    record InsufficientFunds(String message) implements PaymentError {}
    record CardDeclined(String message, String reason) implements PaymentError {
        @Override public String message() { return message + ": " + reason; }
    }
}

Outcome<Receipt> result = processPayment(order);
switch (result) {
    case Outcome.Success<Receipt> s -> handleSuccess(s.value());
    case Outcome.Failure<Receipt> f -> {
        switch (f.cause()) {
            case PaymentError.InsufficientFunds e -> showInsufficientFunds();
            case PaymentError.CardDeclined e -> showDeclined(e.reason());
            default -> showGenericError(f.cause().message());
        }
    }
}
```

---

## CauseException

### Constructor — `new CauseException(Cause)`

Creates a RuntimeException bridge wrapping a Cause.

**Success path:**
```java
Cause cause = Cause.of("not found");
CauseException ex = new CauseException(cause);
assert ex.getMessage().equals("not found");
assert ex.getCause() == null; // SimpleCause has no underlying throwable
```

**Failure path — null cause:**
```java
new CauseException(null); // throws NullPointerException
```

**Edge case — ExceptionalCause preserves throwable:**
```java
IOException io = new IOException("disk full");
CauseException ex = new CauseException(Cause.of(io));
assert ex.getCause() == io; // Java exception chain preserved
```

---

### `cause()`

Returns the original typed Cause for pattern matching recovery.

**Success path:**
```java
Cause original = Cause.of("not found");
CauseException ex = new CauseException(original);
Cause recovered = ex.cause();
assert recovered == original;
```

**Failure path:** *(N/A — always returns the cause)*

**Edge case — CompletionStage recovery:**
```java
CompletionStage<User> stage = asyncOutcome.toCompletionStage();
stage.exceptionally(ex -> {
    if (ex instanceof CauseException ce) {
        Cause cause = ce.cause();
        // pattern match on cause type
    }
    return fallback;
});
```

---

### `equals(Object)` / `hashCode()` / `toString()`

Value semantics based on the wrapped Cause.

**Success path:**
```java
CauseException ex1 = new CauseException(Cause.of("not found"));
CauseException ex2 = new CauseException(Cause.of("not found"));
assert ex1.equals(ex2);
assert ex1.hashCode() == ex2.hashCode();
assert ex1.toString().equals("CauseException(not found)");
```

**Failure path — different causes are not equal:**
```java
CauseException ex1 = new CauseException(Cause.of("not found"));
CauseException ex2 = new CauseException(Cause.of("forbidden"));
assert !ex1.equals(ex2);
```

---

## CompositeCause

### `causes()`

Returns the sequence of aggregated causes.

**Success path:**
```java
CompositeCause composite = (CompositeCause) Cause.all(Cause.of("a"), Cause.of("b"));
Seq<Cause> causes = composite.causes();
assert causes.size() == 2;
```

**Failure path:** *(N/A — always returns non-empty sequence)*

---

### `filter(Class)`

Filters contained causes by type.

**Success path:**
```java
Cause composite = Cause.all(
    Cause.of("text error"),
    Cause.of(new IOException("io error")),
    Cause.of("another text")
);
Seq<Cause.ExceptionalCause> exceptions =
    ((CompositeCause) composite).filter(Cause.ExceptionalCause.class);
assert exceptions.size() == 1;

Seq<Cause.SimpleCause> simples =
    ((CompositeCause) composite).filter(Cause.SimpleCause.class);
assert simples.size() == 2;
```

**Failure path — no matches:**
```java
Seq<Cause.ExceptionalCause> empty =
    ((CompositeCause) Cause.all(Cause.of("a"), Cause.of("b")))
        .filter(Cause.ExceptionalCause.class);
assert empty.isEmpty();
```

---

### `message()`

Returns a lazily-constructed message joining all cause messages with `"; "`.

**Success path:**
```java
Cause composite = Cause.all(Cause.of("a"), Cause.of("b"), Cause.of("c"));
assert composite.message().equals("a; b; c");
```

**Failure path:** *(N/A — always returns a message)*

---

### `equals(Object)` / `hashCode()` / `toString()`

Value semantics based on the contained causes sequence.

**Success path:**
```java
CompositeCause cc1 = (CompositeCause) Cause.all(Cause.of("a"), Cause.of("b"));
CompositeCause cc2 = (CompositeCause) Cause.all(Cause.of("a"), Cause.of("b"));
assert cc1.equals(cc2);
assert cc1.hashCode() == cc2.hashCode();
assert cc1.toString().equals("CompositeCause(SimpleCause[message=a], SimpleCause[message=b])");
```

**Failure path — different causes are not equal:**
```java
CompositeCause cc1 = (CompositeCause) Cause.all(Cause.of("a"), Cause.of("b"));
CompositeCause cc2 = (CompositeCause) Cause.all(Cause.of("x"), Cause.of("y"));
assert !cc1.equals(cc2);
```

---

## Outcome -- Factories

### `success(T)`

Creates a successful outcome containing the given value.

**Success path:**
```java
Outcome<String> ok = Outcome.success("hello");
assert ok.isSuccess();
assert ok.get().equals("hello");
```

**Failure path:** *(N/A — factory always succeeds)*

**Edge case — null is a valid success value:**
```java
Outcome<String> nullOk = Outcome.success(null);
assert nullOk.isSuccess();
assert nullOk.get() == null;
```

---

### `failure(Cause)`

Creates a failed outcome containing the given cause.

**Success path:**
```java
Outcome<String> fail = Outcome.failure(Cause.of("not found"));
assert fail.isFailure();
```

**Failure path — null cause:**
```java
Outcome.failure(null); // throws NullPointerException
```

---

### `of(CheckedSupplier)`

Safely captures a computation that may throw. Fatal throwables are rethrown.

**Success path:**
```java
Outcome<String> ok = Outcome.of(() -> "hello");
assert ok.get().equals("hello");
```

**Failure path — exception captured:**
```java
Outcome<String> fail = Outcome.of(() -> { throw new RuntimeException("boom"); });
assert fail.isFailure();
```

**Edge case — checked exceptions are captured too:**
```java
Outcome<String> fail = Outcome.of(() -> {
    throw new java.io.FileNotFoundException("/tmp/missing");
});
assert fail.isFailure();
```

---

### `narrow(Outcome)`

Safe covariant cast helper.

**Success path:**
```java
Outcome<? extends Number> wide = Outcome.success(42);
Outcome<Number> narrow = Outcome.narrow(wide);
assert narrow.get().equals(42);
```

**Failure path:** *(N/A — type-safe cast)*

---

### `fromEither(Either)`

Creates Outcome from Vavr Either. Left must extend Cause.

**Success path:**
```java
Either<Cause, String> right = Either.right("hello");
Outcome<String> ok = Outcome.fromEither(right);
assert ok.get().equals("hello");
```

**Failure path:**
```java
Either<Cause, String> left = Either.left(Cause.of("error"));
Outcome<String> fail = Outcome.fromEither(left);
assert fail.isFailure();
```

**Edge case — left type must extend Cause:**
```java
// Either<String, User> bad = Either.left("error");
// Outcome.fromEither(bad);  // compile error — String is not Cause
// Fix: convert left first
Either<String, User> bad = Either.left("error");
Outcome<User> o = Outcome.fromEither(bad.mapLeft(Cause::of));
```

---

### `fromTry(Try)`

Creates Outcome from Vavr Try.

**Success path:**
```java
Try<String> ok = Try.success("hello");
Outcome<String> success = Outcome.fromTry(ok);
assert success.get().equals("hello");
```

**Failure path:**
```java
Try<String> fail = Try.failure(new RuntimeException("boom"));
Outcome<String> failure = Outcome.fromTry(fail);
assert failure.isFailure();
// failure cause wraps the original exception as ExceptionalCause
```

**Edge case — CauseException is unwrapped for round-trip:**
```java
Cause original = Cause.of("not found");
Try<String> roundTrip = Try.failure(new CauseException(original));
Outcome<String> outcome = Outcome.fromTry(roundTrip);
// original Cause is preserved, not double-wrapped
```

---

### `fromOption(Option, Supplier)`

Creates Outcome from Vavr Option. None uses the supplied Cause.

**Success path:**
```java
Option<String> some = Option.some("hello");
Outcome<String> ok = Outcome.fromOption(some, () -> Cause.of("missing"));
assert ok.get().equals("hello");
```

**Failure path:**
```java
Option<String> none = Option.none();
Outcome<String> fail = Outcome.fromOption(none, () -> Cause.of("missing"));
assert fail.isFailure();
```

---

## Outcome -- Transformations

### `map(CheckedFunction)`

Transforms the success value. Exceptions in the mapper are captured as Failure.

**Success path:**
```java
Outcome<String> ok = Outcome.success("hello");
Outcome<Integer> mapped = ok.map(String::length);
assert mapped.get() == 5;
```

**Failure path — mapper not invoked on failure:**
```java
Outcome<String> fail = Outcome.failure(Cause.of("error"));
Outcome<Integer> stillFail = fail.map(String::length);
assert stillFail.isFailure();
```

**Edge case — mapper exception captured:**
```java
Outcome<String> ok = Outcome.success("hello");
Outcome<Integer> fail = ok.map(s -> Integer.parseInt(s)); // NumberFormatException
assert fail.isFailure();
```

---

### `flatMap(CheckedFunction)`

Chains a computation that returns Outcome. No double wrapping.

**Success path:**
```java
Outcome<String> ok = Outcome.success("42");
Outcome<Integer> parsed = ok.flatMap(s -> Outcome.of(() -> Integer.parseInt(s)));
assert parsed.get() == 42;
```

**Failure path:**
```java
Outcome<String> fail = Outcome.failure(Cause.of("error"));
Outcome<Integer> stillFail = fail.flatMap(s -> Outcome.success(s.length()));
assert stillFail.isFailure();
```

**Edge case — mapper returns Failure:**
```java
Outcome<String> ok = Outcome.success("hello");
Outcome<Integer> fail = ok.flatMap(s -> Outcome.failure(Cause.of("rejected")));
assert fail.isFailure();
```

---

### `mapCause(CheckedFunction)`

Transforms the failure cause. No-op on Success.

**Success path:**
```java
Outcome<String> fail = Outcome.failure(Cause.of("not found"));
Outcome<String> mapped = fail.mapCause(c -> Cause.of("wrapped: " + c.message()));
// cause message is now "wrapped: not found"
```

**Failure path — no-op on success:**
```java
Outcome<String> ok = Outcome.success("hello");
Outcome<String> stillOk = ok.mapCause(c -> Cause.of("ignored"));
assert stillOk.get().equals("hello");
```

---

### `flatMapCause(CheckedFunction)`

Chains on the failure cause. Can recover (return Success) or re-fail (return Failure).

**Success path — recovery:**
```java
Outcome<String> fail = Outcome.failure(Cause.of("not found"));
Outcome<String> recovered = fail.flatMapCause(c -> Outcome.success("default"));
assert recovered.get().equals("default");
```

**Failure path — no-op on success:**
```java
Outcome<String> ok = Outcome.success("hello");
Outcome<String> stillOk = ok.flatMapCause(c -> Outcome.success("ignored"));
assert stillOk.get().equals("hello");
```

---

### `filter(CheckedPredicate, Supplier)`

Filters the success value by a predicate. Returns Failure if predicate is false.

**Success path:**
```java
Outcome<Integer> ok = Outcome.success(42);
Outcome<Integer> filtered = ok.filter(v -> v > 0, () -> Cause.of("must be positive"));
assert filtered.get() == 42;
```

**Failure path — predicate rejects:**
```java
Outcome<Integer> ok = Outcome.success(42);
Outcome<Integer> rejected = ok.filter(v -> v > 100, () -> Cause.of("too small"));
assert rejected.isFailure();
```

**Edge case — no-op on failure:**
```java
Outcome<Integer> fail = Outcome.failure(Cause.of("error"));
Outcome<Integer> stillFail = fail.filter(v -> v > 0, () -> Cause.of("unused"));
assert stillFail.isFailure();
```

---

## Outcome -- Side Effects

### `peek(CheckedConsumer)`

Executes an action on the success value. No-op on Failure.

**Success path:**
```java
Outcome<String> ok = Outcome.success("hello");
ok.peek(v -> System.out.println("Got: " + v)); // prints "Got: hello"
```

**Failure path:**
```java
Outcome<String> fail = Outcome.failure(Cause.of("error"));
fail.peek(v -> System.out.println("Got: " + v)); // does nothing
```

---

### `peekCause(CheckedConsumer)`

Executes an action on the failure cause. No-op on Success.

**Success path:**
```java
Outcome<String> fail = Outcome.failure(Cause.of("error"));
fail.peekCause(c -> System.err.println("Failed: " + c.message()));
// prints "Failed: error"
```

**Failure path:**
```java
Outcome<String> ok = Outcome.success("hello");
ok.peekCause(c -> System.err.println("Failed: " + c.message())); // does nothing
```

---

### `tap(CheckedConsumer, CheckedConsumer)`

Executes the appropriate action based on success/failure state. Takes TWO parameters.

**Success path:**
```java
Outcome<String> ok = Outcome.success("hello");
ok.tap(
    value -> System.out.println("Success: " + value),   // success action
    cause -> System.err.println("Failure: " + cause)     // failure action
); // prints "Success: hello"
```

**Failure path:**
```java
Outcome<String> fail = Outcome.failure(Cause.of("error"));
fail.tap(
    value -> System.out.println("Success: " + value),
    cause -> System.err.println("Failure: " + cause.message())
); // prints "Failure: error"
```

---

## Outcome -- Recovery

### `recover(CheckedFunction)`

Maps failure cause to a success value. Result is wrapped in Success automatically.

**Success path:**
```java
Outcome<String> fail = Outcome.failure(Cause.of("not found"));
Outcome<String> recovered = fail.recover(cause -> "default");
assert recovered.get().equals("default");
```

**Failure path — no-op on success:**
```java
Outcome<String> ok = Outcome.success("hello");
Outcome<String> stillOk = ok.recover(cause -> "ignored");
assert stillOk.get().equals("hello");
```

---

### `recoverWith(CheckedFunction)`

Maps failure cause to a new Outcome. You control whether the result is Success or Failure.

**Success path:**
```java
Outcome<String> fail = Outcome.failure(Cause.of("not found"));
Outcome<String> recovered = fail.recoverWith(cause -> Outcome.success("default"));
assert recovered.get().equals("default");
```

**Failure path — re-fail with different cause:**
```java
Outcome<String> fail = Outcome.failure(Cause.of("not found"));
Outcome<String> reFailed = fail.recoverWith(cause ->
    Outcome.failure(Cause.of("wrapped: " + cause.message())));
assert reFailed.isFailure();
```

---

### `orElse(CheckedSupplier)`

Provides an alternative Outcome on failure. No-op on Success.

**Success path:**
```java
Outcome<String> fail = Outcome.failure(Cause.of("not found"));
Outcome<String> alt = fail.orElse(() -> Outcome.success("fallback"));
assert alt.get().equals("fallback");
```

**Failure path — no-op on success:**
```java
Outcome<String> ok = Outcome.success("hello");
Outcome<String> stillOk = ok.orElse(() -> Outcome.success("ignored"));
assert stillOk.get().equals("hello");
```

---

## Outcome -- Terminal

### `fold(CheckedFunction, CheckedFunction)`

Catamorphism. Applies the appropriate mapper and wraps the result in a new Outcome.

> **Important:** `fold()` returns `Outcome<R>`, NOT `R`.

**Success path:**
```java
Outcome<String> ok = Outcome.success("hello");
Outcome<Integer> folded = ok.fold(cause -> -1, String::length);
assert folded.get() == 5;
```

**Failure path:**
```java
Outcome<String> fail = Outcome.failure(Cause.of("error"));
Outcome<Integer> folded = fail.fold(cause -> -1, String::length);
assert folded.get() == -1;
```

**Edge case — unwrapping the result:**
```java
Outcome<String> result = Outcome.success("hello");
Outcome<String> dto = result.fold(
    cause -> "error: " + cause.message(),
    value -> "ok: " + value
);
String unwrapped = dto.get(); // "ok: hello"
```

---

### `get()`

Unwraps the success value or throws NoSuchElementException.

**Success path:**
```java
Outcome<String> ok = Outcome.success("hello");
String value = ok.get();
assert value.equals("hello");
```

**Failure path:**
```java
Outcome<String> fail = Outcome.failure(Cause.of("error"));
fail.get(); // throws NoSuchElementException
```

**Edge case — safe alternatives:** See [Value\<T\> inherited methods](#valuet-inherited--getorelset--getorelsegsupplier--tojavaoptional--isempty--iterator) below.

---

### `isSuccess()` / `isFailure()`

State inspection.

**Success path:**
```java
Outcome<String> ok = Outcome.success("hello");
assert ok.isSuccess();
assert !ok.isFailure();
```

**Failure path:**
```java
Outcome<String> fail = Outcome.failure(Cause.of("error"));
assert fail.isFailure();
assert !fail.isSuccess();
```

---

### Value\<T\> inherited — `getOrElse(T)` / `getOrElseGet(Supplier)` / `toJavaOptional()` / `isEmpty()` / `iterator()`

Outcome implements Vavr's `Value<T>` contract. These methods are inherited, not overridden.

**`getOrElse` / `getOrElseGet`:**
```java
Outcome<String> fail = Outcome.failure(Cause.of("error"));
String safe = fail.getOrElse("default");          // "default"
String lazy = fail.getOrElseGet(() -> "computed"); // "computed"

Outcome<String> ok = Outcome.success("hello");
String value = ok.getOrElse("default");            // "hello"
```

**`toJavaOptional`:**
```java
Outcome<String> ok = Outcome.success("hello");
assert ok.toJavaOptional().equals(java.util.Optional.of("hello"));

Outcome<String> fail = Outcome.failure(Cause.of("error"));
assert fail.toJavaOptional().isEmpty();
```

**`isEmpty`:**
```java
Outcome<String> ok = Outcome.success("hello");
assert !ok.isEmpty();  // Success is not empty

Outcome<String> fail = Outcome.failure(Cause.of("error"));
assert fail.isEmpty();  // Failure is empty
```

**`iterator`:**
```java
Outcome<String> ok = Outcome.success("hello");
assert ok.iterator().hasNext(); // single-element iterator

Outcome<String> fail = Outcome.failure(Cause.of("error"));
assert !fail.iterator().hasNext(); // empty iterator
```

> **Note:** `getOrElseGet(Function<Cause, T>)` does NOT exist — only `getOrElseGet(Supplier<T>)` from Vavr's Value contract.

---

## Outcome -- Conversions

### `toEither()`

Converts to Vavr Either. Success becomes Right, Failure becomes Left.

**Success path:**
```java
Outcome<String> ok = Outcome.success("hello");
Either<Cause, String> right = ok.toEither();
assert right.isRight();
assert right.get().equals("hello");
```

**Failure path:**
```java
Outcome<String> fail = Outcome.failure(Cause.of("error"));
Either<Cause, String> left = fail.toEither();
assert left.isLeft();
assert left.getLeft().message().equals("error");
```

---

### `toTry()`

Converts to Vavr Try. Failure wraps Cause in CauseException.

**Success path:**
```java
Outcome<String> ok = Outcome.success("hello");
Try<String> tryOk = ok.toTry();
assert tryOk.isSuccess();
```

**Failure path:**
```java
Outcome<String> fail = Outcome.failure(Cause.of("error"));
Try<String> tryFail = fail.toTry();
assert tryFail.isFailure();
assert tryFail.getCause() instanceof CauseException;
```

---

### `toAsync()`

Lifts to an already-completed AsyncOutcome.

**Success path:**
```java
Outcome<String> ok = Outcome.success("hello");
AsyncOutcome<String> async = ok.toAsync();
assert async.join().get().equals("hello");
```

**Failure path:**
```java
Outcome<String> fail = Outcome.failure(Cause.of("error"));
AsyncOutcome<String> async = fail.toAsync();
assert async.join().isFailure();
```

---

### `toAsync(Executor)`

Lifts to an AsyncOutcome that completes on the given executor.

**Success path:**
```java
Executor pool = Executors.newFixedThreadPool(4);
Outcome<String> ok = Outcome.success("hello");
AsyncOutcome<String> async = ok.toAsync(pool);
assert async.join().get().equals("hello");
```

**Failure path:** *(same as toAsync() but runs on the specified executor)*

---

## Outcome -- Combinators

### `zip`

Combines 2-8 Outcomes into a Tuple, fail-fast on the first Failure.

**Success path (2-arity):**
```java
Outcome<Tuple2<String, Integer>> both = Outcome.zip(
    Outcome.success("hello"),
    Outcome.success(42)
);
assert both.get()._1.equals("hello");
assert both.get()._2 == 42;
```

**Failure path:**
```java
Outcome<Tuple2<String, Integer>> fail = Outcome.zip(
    Outcome.failure(Cause.of("bad")),
    Outcome.success(42)
);
assert fail.isFailure(); // fail-fast, stops at first failure
```

> `zip` also supports 3 through 8 parameters, returning `Tuple3` through `Tuple8`.

---

### `sequence`

Sequences a collection of Outcomes into Outcome\<Seq\<T\>\>, fail-fast.

**Success path:**
```java
Outcome<Seq<String>> ok = Outcome.sequence(
    List.of(Outcome.success("a"), Outcome.success("b"))
);
assert ok.get().size() == 2;
```

**Failure path:**
```java
Outcome<Seq<String>> fail = Outcome.sequence(
    List.of(Outcome.success("a"), Outcome.failure(Cause.of("bad")))
);
assert fail.isFailure(); // fail-fast
```

---

### `traverse`

Applies a mapper to each element and sequences the results, fail-fast.

**Success path:**
```java
Outcome<Seq<Integer>> ok = Outcome.traverse(
    List.of("1", "2", "3"),
    s -> Outcome.of(() -> Integer.parseInt(s))
);
assert ok.get().size() == 3;
```

**Failure path:**
```java
Outcome<Seq<Integer>> fail = Outcome.traverse(
    List.of("1", "bad"),
    s -> Outcome.of(() -> Integer.parseInt(s))
);
assert fail.isFailure(); // fails on "bad"
```

---

### `zipAccumulating`

Combines 2-8 Outcomes, accumulating ALL errors into CompositeCause.

**Success path (2-arity):**
```java
Outcome<Tuple2<String, Integer>> both = Outcome.zipAccumulating(
    Outcome.success("hello"),
    Outcome.success(42)
);
assert both.get()._1.equals("hello");
```

**Failure path — all errors collected:**
```java
Outcome<Tuple2<String, Integer>> fail = Outcome.zipAccumulating(
    Outcome.failure(Cause.of("bad1")),
    Outcome.failure(Cause.of("bad2"))
);
assert fail.isFailure();
CompositeCause errors = (CompositeCause) ((Outcome.Failure<?>) fail).cause();
assert errors.causes().size() == 2; // both errors collected
```

> `zipAccumulating` also supports 3 through 8 parameters, returning `Tuple3` through `Tuple8`.

---

### `sequenceAccumulating`

Sequences a collection, accumulating all errors.

**Success path:**
```java
Outcome<Seq<String>> ok = Outcome.sequenceAccumulating(
    List.of(Outcome.success("a"), Outcome.success("b"))
);
assert ok.get().size() == 2;
```

**Failure path:**
```java
Outcome<Seq<String>> fail = Outcome.sequenceAccumulating(List.of(
    Outcome.failure(Cause.of("e1")),
    Outcome.success("ok"),
    Outcome.failure(Cause.of("e2"))
));
assert fail.isFailure();
// CompositeCause with 2 errors — "ok" element ignored
```

---

### `traverseAccumulating`

Applies a mapper to each element and accumulates all errors.

**Success path:**
```java
Outcome<Seq<Integer>> ok = Outcome.traverseAccumulating(
    List.of("1", "2", "3"),
    s -> Outcome.of(() -> Integer.parseInt(s))
);
assert ok.get().size() == 3;
```

**Failure path:**
```java
Outcome<Seq<Integer>> fail = Outcome.traverseAccumulating(
    List.of("1", "bad1", "bad2"),
    s -> Outcome.of(() -> Integer.parseInt(s))
);
assert fail.isFailure();
// CompositeCause with 2 errors — both "bad1" and "bad2" collected
```

---

## AsyncOutcome -- Factories

### `success(T)`

Creates an already-completed AsyncOutcome containing Success.

**Success path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.success("hello");
assert ao.join().get().equals("hello");
```

**Failure path:** *(N/A — factory always succeeds)*

---

### `failure(Cause)`

Creates an already-completed AsyncOutcome containing Failure.

**Success path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.failure(Cause.of("error"));
assert ao.join().isFailure();
```

**Failure path:** *(N/A — factory always succeeds)*

---

### `of(CompletableFuture)`

Wraps a CompletableFuture. Normal completion becomes Success, exceptional completion becomes Failure.

**Success path:**
```java
CompletableFuture<String> cf = CompletableFuture.completedFuture("hello");
AsyncOutcome<String> ao = AsyncOutcome.of(cf);
assert ao.join().get().equals("hello");
```

**Failure path:**
```java
CompletableFuture<String> cf = CompletableFuture.failedFuture(new IOException("timeout"));
AsyncOutcome<String> ao = AsyncOutcome.of(cf);
assert ao.join().isFailure();
```

---

### `of(CompletableFuture, Function)`

Wraps a CompletableFuture with a custom error mapper.

**Success path:**
```java
CompletableFuture<String> cf = CompletableFuture.completedFuture("hello");
AsyncOutcome<String> ao = AsyncOutcome.of(cf, ex -> Cause.of("custom: " + ex.getMessage()));
assert ao.join().get().equals("hello"); // error mapper not invoked on success
```

**Failure path — custom error mapping:**
```java
CompletableFuture<String> cf = CompletableFuture.failedFuture(new IOException("timeout"));
AsyncOutcome<String> ao = AsyncOutcome.of(cf, ex -> Cause.of("IO failed: " + ex.getMessage()));
Outcome<String> result = ao.join();
assert result.isFailure();
// cause message is "IO failed: timeout"
```

---

### `supply(Supplier, Executor)`

Runs a supplier on the given executor. Result is captured as Success; exceptions as Failure.

> **Important:** `supply` always requires an explicit `Executor` parameter.

**Success path:**
```java
Executor pool = Executors.newFixedThreadPool(4);
AsyncOutcome<String> ao = AsyncOutcome.supply(() -> "computed", pool);
assert ao.join().get().equals("computed");
```

**Failure path:**
```java
Executor pool = Executors.newFixedThreadPool(4);
AsyncOutcome<String> ao = AsyncOutcome.supply(() -> {
    throw new RuntimeException("boom");
}, pool);
assert ao.join().isFailure();
```

---

### `supplyOutcome(Supplier, Executor)`

Runs a supplier returning Outcome on the given executor.

**Success path:**
```java
Executor pool = Executors.newFixedThreadPool(4);
AsyncOutcome<String> ao = AsyncOutcome.supplyOutcome(
    () -> Outcome.success("from sync"), pool
);
assert ao.join().get().equals("from sync");
```

**Failure path:**
```java
Executor pool = Executors.newFixedThreadPool(4);
AsyncOutcome<String> ao = AsyncOutcome.supplyOutcome(
    () -> Outcome.failure(Cause.of("sync error")), pool
);
assert ao.join().isFailure();
```

---

## AsyncOutcome -- Transformations

### `map(CheckedFunction)`

Transforms the success value asynchronously. Short-circuits on Failure.

**Success path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.success("hello");
AsyncOutcome<Integer> mapped = ao.map(String::length);
assert mapped.join().get() == 5;
```

**Failure path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.failure(Cause.of("error"));
AsyncOutcome<Integer> stillFail = ao.map(String::length);
assert stillFail.join().isFailure();
```

> Executor overload: `ao.map(String::length, myExecutor)`

---

### `mapAsync(CheckedFunction)`

Transforms the success value with a function returning CompletableFuture.

**Success path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.success("hello");
AsyncOutcome<Integer> mapped = ao.mapAsync(
    s -> CompletableFuture.completedFuture(s.length())
);
assert mapped.join().get() == 5;
```

**Failure path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.failure(Cause.of("error"));
AsyncOutcome<Integer> stillFail = ao.mapAsync(
    s -> CompletableFuture.completedFuture(s.length())
);
assert stillFail.join().isFailure();
```

> Executor overload: `ao.mapAsync(mapper, myExecutor)`

---

### `flatMap(CheckedFunction)`

Chains with a function returning Outcome (sync). Short-circuits on Failure.

**Success path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.success("42");
AsyncOutcome<Integer> parsed = ao.flatMap(s -> Outcome.of(() -> Integer.parseInt(s)));
assert parsed.join().get() == 42;
```

**Failure path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.failure(Cause.of("error"));
AsyncOutcome<Integer> stillFail = ao.flatMap(s -> Outcome.success(s.length()));
assert stillFail.join().isFailure();
```

> Executor overload: `ao.flatMap(mapper, myExecutor)`

---

### `flatMapAsync(CheckedFunction)`

Chains with a function returning AsyncOutcome. Short-circuits on Failure.

> **Important:** When the lambda returns `AsyncOutcome`, use `flatMapAsync`, NOT `flatMap`.

**Success path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.success("42");
AsyncOutcome<Integer> parsed = ao.flatMapAsync(
    s -> AsyncOutcome.supply(() -> Integer.parseInt(s), executor)
);
assert parsed.join().get() == 42;
```

**Failure path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.failure(Cause.of("error"));
AsyncOutcome<Integer> stillFail = ao.flatMapAsync(
    s -> AsyncOutcome.success(s.length())
);
assert stillFail.join().isFailure();
```

> Executor overload: `ao.flatMapAsync(mapper, myExecutor)`

---

## AsyncOutcome -- Timeout

### `timeout(Duration, Cause)`

Returns a new AsyncOutcome that resolves to Failure if the computation doesn't complete in time. The original computation is NOT cancelled.

**Success path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.success("fast");
AsyncOutcome<String> timed = ao.timeout(Duration.ofSeconds(5), Cause.of("too slow"));
assert timed.join().get().equals("fast");
```

**Failure path:**
```java
CompletableFuture<String> slow = new CompletableFuture<>(); // never completes
AsyncOutcome<String> ao = AsyncOutcome.of(slow);
AsyncOutcome<String> timed = ao.timeout(Duration.ofMillis(100), Cause.of("timeout!"));
assert timed.join().isFailure(); // resolves to Failure after 100ms
```

---

## AsyncOutcome -- Side Effects

### `peek(CheckedConsumer)`

Executes an action on the success value asynchronously. Short-circuits on Failure.

**Success path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.success("hello");
AsyncOutcome<String> peeked = ao.peek(v -> System.out.println("Got: " + v));
assert peeked.join().get().equals("hello");
```

**Failure path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.failure(Cause.of("error"));
AsyncOutcome<String> peeked = ao.peek(v -> System.out.println("Got: " + v));
assert peeked.join().isFailure(); // action not invoked
```

> Executor overload: `ao.peek(action, myExecutor)`

---

### `peekCause(CheckedConsumer)`

Executes an action on the failure cause asynchronously. Short-circuits on Success.

**Success path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.failure(Cause.of("error"));
AsyncOutcome<String> peeked = ao.peekCause(c -> System.err.println("Failed: " + c.message()));
assert peeked.join().isFailure();
```

**Failure path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.success("hello");
AsyncOutcome<String> peeked = ao.peekCause(c -> System.err.println("Failed: " + c.message()));
assert peeked.join().get().equals("hello"); // action not invoked
```

> Executor overload: `ao.peekCause(action, myExecutor)`

---

### `tap(CheckedConsumer, CheckedConsumer)`

Executes the appropriate action based on success/failure state. Takes TWO parameters.

**Success path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.success("hello");
AsyncOutcome<String> tapped = ao.tap(
    value -> System.out.println("Success: " + value),
    cause -> System.err.println("Failure: " + cause.message())
);
assert tapped.join().get().equals("hello");
```

**Failure path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.failure(Cause.of("error"));
AsyncOutcome<String> tapped = ao.tap(
    value -> System.out.println("Success: " + value),
    cause -> System.err.println("Failure: " + cause.message())
);
assert tapped.join().isFailure();
```

> Executor overload: `ao.tap(successAction, failureAction, myExecutor)`

---

## AsyncOutcome -- Recovery

### `recover(CheckedFunction)`

Maps failure cause to a success value asynchronously.

**Success path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.failure(Cause.of("not found"));
AsyncOutcome<String> recovered = ao.recover(cause -> "default");
assert recovered.join().get().equals("default");
```

**Failure path — no-op on success:**
```java
AsyncOutcome<String> ao = AsyncOutcome.success("hello");
AsyncOutcome<String> stillOk = ao.recover(cause -> "ignored");
assert stillOk.join().get().equals("hello");
```

> Executor overload: `ao.recover(mapper, myExecutor)`

---

### `recoverWith(CheckedFunction)`

Maps failure cause to a new AsyncOutcome. You control the result.

> **Important:** On `AsyncOutcome`, `recoverWith` lambda must return `AsyncOutcome<T>`, NOT `Outcome<T>`.

**Success path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.failure(Cause.of("not found"));
AsyncOutcome<String> recovered = ao.recoverWith(cause -> AsyncOutcome.success("fallback"));
assert recovered.join().get().equals("fallback");
```

**Failure path — re-fail:**
```java
AsyncOutcome<String> ao = AsyncOutcome.failure(Cause.of("not found"));
AsyncOutcome<String> reFailed = ao.recoverWith(cause ->
    AsyncOutcome.failure(Cause.of("still broken"))
);
assert reFailed.join().isFailure();
```

> Executor overload: `ao.recoverWith(mapper, myExecutor)`

---

### `orElse(CheckedSupplier)`

Provides a fallback AsyncOutcome on failure. No-op on Success.

**Success path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.failure(Cause.of("not found"));
AsyncOutcome<String> alt = ao.orElse(() -> AsyncOutcome.success("fallback"));
assert alt.join().get().equals("fallback");
```

**Failure path — no-op on success:**
```java
AsyncOutcome<String> ao = AsyncOutcome.success("hello");
AsyncOutcome<String> stillOk = ao.orElse(() -> AsyncOutcome.success("ignored"));
assert stillOk.join().get().equals("hello");
```

> Executor overload: `ao.orElse(supplier, myExecutor)`

---

## AsyncOutcome -- Terminal

### `fold(CheckedFunction, CheckedFunction)`

Catamorphism. Applies the appropriate mapper, returns AsyncOutcome\<R\>.

> **Important:** `fold()` returns `AsyncOutcome<R>`, NOT `R`.

**Success path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.success("hello");
AsyncOutcome<Integer> folded = ao.fold(cause -> -1, String::length);
assert folded.join().get() == 5;
```

**Failure path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.failure(Cause.of("error"));
AsyncOutcome<Integer> folded = ao.fold(cause -> -1, String::length);
assert folded.join().get() == -1;
```

> Executor overload: `ao.fold(failureMapper, successMapper, myExecutor)`

---

### `join()`

Blocks until completion and returns the resolved Outcome. Never throws.

**Success path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.success("hello");
Outcome<String> result = ao.join();
assert result.get().equals("hello");
```

**Failure path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.failure(Cause.of("error"));
Outcome<String> result = ao.join();
assert result.isFailure();
```

---

### `join(Duration)`

Blocks up to the given duration. Returns Failure on timeout.

**Success path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.success("hello");
Outcome<String> result = ao.join(Duration.ofSeconds(5));
assert result.get().equals("hello");
```

**Failure path — timeout:**
```java
CompletableFuture<String> slow = new CompletableFuture<>(); // never completes
AsyncOutcome<String> ao = AsyncOutcome.of(slow);
Outcome<String> result = ao.join(Duration.ofMillis(100));
assert result.isFailure(); // "Timeout after PT0.1S"
```

---

## AsyncOutcome -- Conversions

### `toCompletableFuture()`

Returns the underlying `CompletableFuture<Outcome<T>>`. Lossless.

> **Important:** Returns `CompletableFuture<Outcome<T>>`, NOT `CompletableFuture<T>`.

**Success path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.success("hello");
CompletableFuture<Outcome<String>> raw = ao.toCompletableFuture();
assert raw.join().get().equals("hello");
```

**Failure path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.failure(Cause.of("error"));
CompletableFuture<Outcome<String>> raw = ao.toCompletableFuture();
assert raw.join().isFailure();
```

---

### `toCompletionStage()`

Returns a `CompletionStage<T>` that completes exceptionally with CauseException on Failure. Lossy.

> **Important:** `toCompletionStage()` is on `AsyncOutcome`, NOT on `Outcome`. To get CompletionStage from sync Outcome, lift first: `outcome.toAsync().toCompletionStage()`.

**Success path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.success("hello");
CompletionStage<String> stage = ao.toCompletionStage();
assert stage.toCompletableFuture().join().equals("hello");
```

**Failure path:**
```java
AsyncOutcome<String> ao = AsyncOutcome.failure(Cause.of("error"));
CompletionStage<String> stage = ao.toCompletionStage();
stage.toCompletableFuture().exceptionally(ex -> {
    assert ex instanceof CauseException;
    return "recovered";
}).join();
```

**Edge case — from sync Outcome:**
```java
Outcome<String> syncResult = Outcome.success("hello");
// syncResult.toCompletionStage();  // DOES NOT EXIST — compile error
CompletionStage<String> stage = syncResult.toAsync().toCompletionStage(); // lift first
```

---

## AsyncOutcome -- Combinators

### `zip`

Combines 2-8 AsyncOutcomes in parallel, fail-fast on the first Failure.

**Success path (2-arity):**
```java
AsyncOutcome<Tuple2<String, Integer>> both = AsyncOutcome.zip(
    AsyncOutcome.success("hello"),
    AsyncOutcome.success(42)
);
assert both.join().get()._1.equals("hello");
assert both.join().get()._2 == 42;
```

**Failure path:**
```java
AsyncOutcome<Tuple2<String, Integer>> fail = AsyncOutcome.zip(
    AsyncOutcome.failure(Cause.of("bad")),
    AsyncOutcome.success(42)
);
assert fail.join().isFailure();
```

> `zip` also supports 3 through 8 parameters, returning `Tuple3` through `Tuple8`.

---

### `sequence`

Sequences a collection of AsyncOutcomes in parallel, fail-fast.

**Success path:**
```java
AsyncOutcome<Seq<String>> ok = AsyncOutcome.sequence(
    List.of(AsyncOutcome.success("a"), AsyncOutcome.success("b"))
);
assert ok.join().get().size() == 2;
```

**Failure path:**
```java
AsyncOutcome<Seq<String>> fail = AsyncOutcome.sequence(
    List.of(AsyncOutcome.success("a"), AsyncOutcome.failure(Cause.of("bad")))
);
assert fail.join().isFailure();
```

---

### `traverse`

Applies a mapper to each element producing AsyncOutcomes, runs in parallel, sequences fail-fast.

**Success path:**
```java
Executor pool = Executors.newFixedThreadPool(4);
AsyncOutcome<Seq<String>> results = AsyncOutcome.traverse(
    List.of(1, 2, 3),
    id -> AsyncOutcome.supply(() -> "item-" + id, pool)
);
assert results.join().get().size() == 3;
```

**Failure path:**
```java
AsyncOutcome<Seq<Integer>> fail = AsyncOutcome.traverse(
    List.of("1", "bad"),
    s -> AsyncOutcome.supply(() -> Integer.parseInt(s), pool)
);
assert fail.join().isFailure();
```

---

### `zipAccumulating`

Combines 2-8 AsyncOutcomes in parallel, accumulating ALL errors.

**Success path (2-arity):**
```java
AsyncOutcome<Tuple2<String, Integer>> both = AsyncOutcome.zipAccumulating(
    AsyncOutcome.success("hello"),
    AsyncOutcome.success(42)
);
assert both.join().get()._1.equals("hello");
```

**Failure path — all errors collected:**
```java
AsyncOutcome<Tuple2<String, Integer>> fail = AsyncOutcome.zipAccumulating(
    AsyncOutcome.failure(Cause.of("bad1")),
    AsyncOutcome.failure(Cause.of("bad2"))
);
Outcome<Tuple2<String, Integer>> result = fail.join();
assert result.isFailure();
CompositeCause errors = (CompositeCause) ((Outcome.Failure<?>) result).cause();
assert errors.causes().size() == 2;
```

> `zipAccumulating` also supports 3 through 8 parameters, returning `Tuple3` through `Tuple8`.

---

### `sequenceAccumulating`

Sequences a collection in parallel, accumulating all errors.

**Success path:**
```java
AsyncOutcome<Seq<String>> ok = AsyncOutcome.sequenceAccumulating(
    List.of(AsyncOutcome.success("a"), AsyncOutcome.success("b"))
);
assert ok.join().get().size() == 2;
```

**Failure path:**
```java
AsyncOutcome<Seq<String>> fail = AsyncOutcome.sequenceAccumulating(List.of(
    AsyncOutcome.failure(Cause.of("e1")),
    AsyncOutcome.success("ok"),
    AsyncOutcome.failure(Cause.of("e2"))
));
Outcome<Seq<String>> result = fail.join();
assert result.isFailure();
// CompositeCause with 2 errors
```

---

### `traverseAccumulating`

Applies a mapper producing AsyncOutcomes, runs in parallel, accumulates all errors.

**Success path:**
```java
AsyncOutcome<Seq<String>> ok = AsyncOutcome.traverseAccumulating(
    List.of(1, 2, 3),
    id -> AsyncOutcome.supply(() -> "item-" + id, pool)
);
assert ok.join().get().size() == 3;
```

**Failure path:**
```java
AsyncOutcome<Seq<Integer>> fail = AsyncOutcome.traverseAccumulating(
    List.of("1", "bad1", "bad2"),
    s -> AsyncOutcome.supply(() -> Integer.parseInt(s), pool)
);
Outcome<Seq<Integer>> result = fail.join();
assert result.isFailure();
// CompositeCause with 2 errors
```

---

### `firstSuccess`

Returns the first AsyncOutcome that resolves to Success. If all fail, returns accumulated causes.

**Success path:**
```java
AsyncOutcome<String> winner = AsyncOutcome.firstSuccess(
    AsyncOutcome.failure(Cause.of("err1")),
    AsyncOutcome.success("fast"),
    AsyncOutcome.success("slow")
);
assert winner.join().get().equals("fast");
```

**Failure path — all fail:**
```java
AsyncOutcome<String> allFail = AsyncOutcome.firstSuccess(
    AsyncOutcome.failure(Cause.of("err1")),
    AsyncOutcome.failure(Cause.of("err2"))
);
assert allFail.join().isFailure();
// CompositeCause with both errors
```

---

### `any`

Returns the first AsyncOutcome to complete, regardless of success or failure.

**Success path:**
```java
AsyncOutcome<String> first = AsyncOutcome.any(
    AsyncOutcome.success("fast"),
    AsyncOutcome.success("slow")
);
assert first.join().isSuccess(); // whichever completes first
```

**Failure path — failure completes first:**
```java
AsyncOutcome<String> first = AsyncOutcome.any(
    AsyncOutcome.failure(Cause.of("instant fail")),
    AsyncOutcome.success("slow")
);
// result depends on which completes first — could be Failure
```
