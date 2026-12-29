# End-to-End Examples

Complete, self-contained examples showing how to combine Outcome library features for real-world patterns. Each example is copy-paste ready and compilable with `outcome-core` + Vavr 1.0.1.

**Prerequisites:** Familiarity with `Outcome`, `AsyncOutcome`, and `Cause` basics. See [tutorial.md](tutorial.md) for a learning-oriented introduction or [api-cookbook.md](api-cookbook.md) for per-method reference.

> All examples assume: `import cz.gil.outcome.*;`, `import java.time.Duration;`, `import java.util.List;` and `import io.vavr.collection.Seq;`. Additional imports are shown per-example where needed.
>
> `List` is `java.util.List`. Services such as `userRepository`, `httpClient` and `log` stand for those of your application.

---

## Example 1: HTTP Handler Pattern

A synchronous request handler that validates input, calls a service, and maps the result to a response DTO. The entire chain uses `Outcome` to avoid try/catch blocks.

### Domain types

```java
record CreateUserRequest(String name, String email) {}
record UserResponse(long id, String name, String email) {}
record User(long id, String name, String email) {}
record HttpResponse(int status, Object body) {}
```

### Implementation

```java
import cz.gil.outcome.*;

Outcome<UserResponse> handleCreateUser(CreateUserRequest request) {
    return validateRequest(request)
        .flatMap(req -> createUser(req))
        .map(user -> new UserResponse(user.id(), user.name(), user.email()));
}

Outcome<CreateUserRequest> validateRequest(CreateUserRequest req) {
    if (req.name() == null || req.name().isBlank()) {
        return Outcome.failure(Cause.of("name is required"));
    }
    if (req.email() == null || !req.email().contains("@")) {
        return Outcome.failure(Cause.of("valid email is required"));
    }
    return Outcome.success(req);
}

Outcome<User> createUser(CreateUserRequest req) {
    return Outcome.of(() -> userRepository.save(new User(0, req.name(), req.email())));
}
```

### Usage

```java
CreateUserRequest request = new CreateUserRequest("Alice", "alice@example.com");
Outcome<UserResponse> result = handleCreateUser(request);

// Collapse both states into the HTTP response; fold returns the value itself
HttpResponse http = result.fold(
    cause -> new HttpResponse(400, cause.message()),
    user -> new HttpResponse(201, user)
);

// Use tap for side effects
result.tap(
    user -> log.info("Created user: {} ({})", user.name(), user.id()),
    cause -> log.warn("Create user failed: {}", cause.message())
);

// Alternative: recover with a default
UserResponse response = result
    .recover(cause -> new UserResponse(0, "unknown", ""))
    .get();
```

With Java 21, a `switch` over the sealed type is an alternative to `fold`:

<!-- doc-example: skip pattern matching for switch needs Java 21 -->
```java
switch (result) {
    case Outcome.Success<UserResponse> s -> respond(201, s.value());
    case Outcome.Failure<UserResponse> f -> respond(400, f.cause().message());
}
```

**Key takeaways:**
- `flatMap` chains validation into service call — failure short-circuits the entire chain
- `fold` or pattern matching on `Success`/`Failure` gives type-safe access to both paths
- No try/catch blocks anywhere — exceptions from `userRepository.save()` are captured by `Outcome.of()`

---

## Example 2: DB Operation Pattern

A database operation that acquires a connection, runs a query, and maps the result. Exception capture with `Outcome.of()` handles JDBC exceptions cleanly.

### Domain types

```java
record Product(long id, String name, double price) {}
```

### Implementation

```java
import cz.gil.outcome.*;
import java.sql.*;
import java.util.NoSuchElementException;
import javax.sql.DataSource;

Outcome<Product> findProductById(DataSource dataSource, long productId) {
    return Outcome.of(() -> {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                 "SELECT id, name, price FROM products WHERE id = ?")) {
            ps.setLong(1, productId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new NoSuchElementException("Product not found: " + productId);
                }
                return new Product(rs.getLong("id"), rs.getString("name"), rs.getDouble("price"));
            }
        }
    });
}

Outcome<List<Product>> findProductsByIds(DataSource dataSource, List<Long> ids) {
    return Outcome.traverse(
        ids,
        id -> findProductById(dataSource, id)
    ).map(seq -> seq.toJavaList());
}
```

### Usage

```java
Outcome<Product> result = findProductById(dataSource, 42);

result.tap(
    product -> log.info("Found product: {} at ${}", product.name(), product.price()),
    cause -> log.warn("Product lookup failed: {}", cause.message())
);

// With recovery
Product product = result
    .recover(cause -> new Product(0, "Unknown", 0.0))
    .get();
```

**Key takeaways:**
- `Outcome.of()` wraps the entire JDBC block — any `SQLException` becomes a typed `Failure`
- `traverse` fetches multiple products, failing fast on the first missing one
- `recover` provides a fallback without try/catch

---

## Example 3: Validation Pipeline

Multi-field validation using `zipAccumulating` to collect ALL validation errors at once, then inspecting errors with `CompositeCause`.

### Domain types

```java
record RegistrationForm(String username, String email, int age) {}
record ValidatedForm(String username, String email, int age) {}
```

### Implementation

```java
import cz.gil.outcome.*;

Outcome<ValidatedForm> validateRegistration(RegistrationForm form) {
    Outcome<String> username = validateUsername(form.username());
    Outcome<String> email = validateEmail(form.email());
    Outcome<Integer> age = validateAge(form.age());

    return Outcome.zipAccumulating(username, email, age)
        .map(tuple -> new ValidatedForm(tuple._1, tuple._2, tuple._3));
}

Outcome<String> validateUsername(String username) {
    if (username == null || username.isBlank()) {
        return Outcome.failure(Cause.of("username is required"));
    }
    if (username.length() < 3) {
        return Outcome.failure(Cause.of("username must be at least 3 characters"));
    }
    return Outcome.success(username.trim());
}

Outcome<String> validateEmail(String email) {
    if (email == null || !email.contains("@")) {
        return Outcome.failure(Cause.of("valid email is required"));
    }
    return Outcome.success(email.toLowerCase().trim());
}

Outcome<Integer> validateAge(int age) {
    if (age < 18) {
        return Outcome.failure(Cause.of("must be at least 18 years old"));
    }
    if (age > 150) {
        return Outcome.failure(Cause.of("invalid age"));
    }
    return Outcome.success(age);
}
```

### Usage

```java
RegistrationForm form = new RegistrationForm("ab", "invalid", 15);
Outcome<ValidatedForm> result = validateRegistration(form);

// Inspect all errors
result.peekCause(cause -> {
    // A single error comes as itself, several as a CompositeCause
    if (cause instanceof CompositeCause composite) {
        System.out.println("Validation errors (" + composite.causes().size() + "):");
        composite.causes().forEach(c -> System.out.println("  - " + c.message()));
        // Output:
        //   Validation errors (3):
        //   - username must be at least 3 characters
        //   - valid email is required
        //   - must be at least 18 years old
    }
});

// Alternative: use traverseAccumulating for list-based validation
List<String> inputs = List.of("valid@email.com", "bad-email", "another@ok.com");
Outcome<Seq<String>> validated = Outcome.traverseAccumulating(
    inputs,
    email -> validateEmail(email)
);
// Failure("valid email is required"): one invalid email, so its cause comes without a CompositeCause
```

**Key takeaways:**
- `zipAccumulating` validates all fields and collects every error — no short-circuiting
- `CompositeCause.causes()` lets you enumerate individual errors for user feedback
- `CompositeCause.filter(Class)` can separate error types if using custom Cause hierarchies

---

## Example 4: Async Fan-Out / Fan-In

Parallel service calls using `AsyncOutcome.zip()`, `sequence()`, and `traverse()`. All calls run concurrently and results are combined.

### Domain types

```java
record UserProfile(String name, String email) {}
record UserOrders(List<String> orderIds) {}
record UserPreferences(String theme, String locale) {}
record UserDashboard(UserProfile profile, UserOrders orders, UserPreferences preferences) {}
```

### Implementation

```java
import cz.gil.outcome.*;
import java.util.concurrent.*;

Executor pool = Executors.newFixedThreadPool(8);

// Simulate async service calls
AsyncOutcome<UserProfile> fetchProfile(long userId) {
    return AsyncOutcome.supply(
        () -> profileService.getProfile(userId), pool);
}

AsyncOutcome<UserOrders> fetchOrders(long userId) {
    return AsyncOutcome.supply(
        () -> orderService.getOrders(userId), pool);
}

AsyncOutcome<UserPreferences> fetchPreferences(long userId) {
    return AsyncOutcome.supply(
        () -> preferenceService.getPreferences(userId), pool);
}

// Fan-out: 3 parallel calls, fan-in: combine into dashboard
AsyncOutcome<UserDashboard> loadDashboard(long userId) {
    return AsyncOutcome.zip(
        fetchProfile(userId),
        fetchOrders(userId),
        fetchPreferences(userId)
    ).map(tuple -> new UserDashboard(tuple._1, tuple._2, tuple._3));
}

// Fan-out: N parallel calls with traverse
AsyncOutcome<Seq<UserProfile>> loadMultipleProfiles(List<Long> userIds) {
    return AsyncOutcome.traverse(
        userIds,
        id -> fetchProfile(id)
    );
}

// Fan-out with error accumulation
AsyncOutcome<Seq<UserProfile>> loadMultipleProfilesAccumulating(List<Long> userIds) {
    return AsyncOutcome.traverseAccumulating(
        userIds,
        id -> fetchProfile(id)
    );
}
```

### Usage

```java
// Dashboard: all 3 calls run in parallel
AsyncOutcome<UserDashboard> dashboard = loadDashboard(42);
Outcome<UserDashboard> result = dashboard.join(Duration.ofSeconds(10));

result.tap(
    d -> renderDashboard(d),
    cause -> renderError(cause.message())
);

// Multiple profiles: N calls in parallel, fail-fast
AsyncOutcome<Seq<UserProfile>> profiles = loadMultipleProfiles(
    List.of(1L, 2L, 3L, 4L, 5L));
Outcome<Seq<UserProfile>> allProfiles = profiles.join(Duration.ofSeconds(15));

// Multiple profiles: accumulate all errors
AsyncOutcome<Seq<UserProfile>> profilesAccum = loadMultipleProfilesAccumulating(
    List.of(1L, 2L, 3L));
Outcome<Seq<UserProfile>> accumResult = profilesAccum.join(Duration.ofSeconds(15));
accumResult.peekCause(cause -> {
    if (cause instanceof CompositeCause composite) {
        // See which profile lookups failed
        composite.causes().forEach(c -> log.warn("Profile fetch failed: {}", c.message()));
    }
});
```

**Key takeaways:**
- The service calls run in parallel, `AsyncOutcome.zip` combines their results
- `zip` and `traverse` complete as soon as one call fails, without waiting for the rest; the other calls keep running, nothing is cancelled
- `traverse` is the N-arity equivalent of `zip` for dynamic-size collections
- `traverseAccumulating` waits for all calls and collects all errors
- `join(Duration)` adds a safety timeout so the caller never blocks forever

---

## Example 5: Timeout + Retry Pattern

Using `timeout()` + `recoverWithAsync()` to implement retry logic with backoff. Each attempt has a deadline, and failures trigger the next attempt.

### Domain types

```java
record ApiResponse(int statusCode, String body) {}
```

### Implementation

```java
import cz.gil.outcome.*;
import java.time.Duration;
import java.util.concurrent.*;

Executor pool = Executors.newFixedThreadPool(4);

AsyncOutcome<ApiResponse> callExternalApi(String url) {
    return AsyncOutcome.supply(() -> httpClient.get(url), pool);
}

AsyncOutcome<ApiResponse> callWithTimeout(String url, Duration timeout) {
    return callExternalApi(url)
        .timeout(timeout, Cause.of("API call timed out after " + timeout));
}

// Retry with exponential backoff
AsyncOutcome<ApiResponse> callWithRetry(String url, int maxAttempts, Duration baseTimeout) {
    AsyncOutcome<ApiResponse> attempt = callWithTimeout(url, baseTimeout);

    for (int i = 1; i < maxAttempts; i++) {
        final int attemptNum = i;
        final Duration timeout = baseTimeout.multipliedBy(1L << attemptNum); // exponential backoff
        final long delayMs = 100L * (1L << attemptNum);

        attempt = attempt.recoverWithAsync(cause -> {
            log.warn("Attempt {} failed: {}. Retrying with timeout {}...",
                attemptNum, cause.message(), timeout);

            // Use delayedExecutor for non-blocking backoff delay
            Executor delayed = CompletableFuture.delayedExecutor(delayMs, TimeUnit.MILLISECONDS, pool);
            return AsyncOutcome.supply(() -> httpClient.get(url), delayed)
                .timeout(timeout, Cause.of("Retry " + attemptNum + " timed out after " + timeout));
        });
    }

    return attempt;
}
```

### Usage

```java
// Simple timeout
AsyncOutcome<ApiResponse> simple = callWithTimeout(
    "https://api.example.com/data",
    Duration.ofSeconds(5)
);

// With retry (3 attempts, starting with 2s timeout, doubling each time)
AsyncOutcome<ApiResponse> resilient = callWithRetry(
    "https://api.example.com/data",
    3,
    Duration.ofSeconds(2)
);

Outcome<ApiResponse> result = resilient.join(Duration.ofSeconds(30));

result.tap(
    response -> log.info("API returned: {} {}", response.statusCode(), response.body()),
    cause -> log.error("All retry attempts failed: {}", cause.message())
);

// Combining timeout with parallel fallback
AsyncOutcome<ApiResponse> primary = callWithTimeout(
    "https://primary-api.example.com/data", Duration.ofSeconds(3));
AsyncOutcome<ApiResponse> fallback = callWithTimeout(
    "https://fallback-api.example.com/data", Duration.ofSeconds(5));

AsyncOutcome<ApiResponse> withFallback = AsyncOutcome.firstSuccess(primary, fallback);
// Returns whichever succeeds first; if both fail, returns accumulated causes
```

**Key takeaways:**
- `timeout()` doesn't cancel the original computation — it races against a deadline
- After a timeout, the next step may run on the JDK's delay-scheduler thread; here it only logs and starts the next attempt on `pool`. Pass an executor to a step that takes long or blocks
- `recoverWithAsync()` chains retry attempts — each failed attempt triggers the next
- Exponential backoff is natural: multiply the timeout and delay for each retry
- `firstSuccess` provides parallel redundancy — fire both primary and fallback simultaneously
