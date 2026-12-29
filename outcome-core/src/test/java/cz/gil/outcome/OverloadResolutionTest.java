package cz.gil.outcome;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

import io.vavr.Value;
import org.junit.jupiter.api.Test;

/**
 * S1: every shape of argument to {@code map} and {@code peek} compiles without a cast, although
 * both the checked overload and the one inherited from Vavr {@code Value} apply. A shape that
 * becomes ambiguous again fails the compilation of this class.
 */
class OverloadResolutionTest {

    private static final List<String> SEEN = new ArrayList<>();

    static String overloaded(Integer i) { return "i" + i; }
    static String overloaded(Object o) { return "o" + o; }
    static String checked(Integer i) throws IOException { throw new IOException("io" + i); }

    static void see(Object o) { SEEN.add("see" + o); }
    static void overloadedSee(Integer i) { SEEN.add("i" + i); }
    static void overloadedSee(Object o) { SEEN.add("o" + o); }
    static void checkedSee(Integer i) throws IOException { throw new IOException("io" + i); }

    private final Outcome<Integer> ok = Outcome.success(42);

    @Test
    void shouldResolveMapForEveryShapeOfArgument() {
        Outcome<String> implicit = ok.map(n -> "Value: " + n);
        Outcome<String> explicit = ok.map((Integer n) -> "Value: " + n);
        Outcome<String> block = ok.map(n -> { return "Value: " + n; });
        Outcome<String> exactRef = ok.map(Object::toString);
        Outcome<String> inexactRef = ok.map(String::valueOf);
        Outcome<String> overloadedRef = ok.map(OverloadResolutionTest::overloaded);
        Outcome<String> checkedRef = ok.map(OverloadResolutionTest::checked);
        Outcome<String> checkedLambda = ok.map(n -> { if (n > 0) throw new IOException("x"); return "y"; });
        Function<Object, String> f = o -> "f" + o;
        Outcome<String> variable = ok.map(f);
        Outcome.CheckedFunction<Object, String> cf = o -> "cf" + o;
        Outcome<String> checkedVariable = ok.map(cf);
        Value<Integer> asValue = ok;
        Value<String> viaValue = asValue.map(n -> "v" + n);
        int chained = ok.map(n -> n + 1).map(n -> n * 2).get();

        assertThat(implicit).isEqualTo(explicit).isEqualTo(block).isEqualTo(Outcome.success("Value: 42"));
        assertThat(exactRef.get()).isEqualTo("42");
        assertThat(inexactRef.get()).isEqualTo("42");
        assertThat(overloadedRef.get()).isEqualTo("i42");
        assertThat(checkedRef.causeOption().get().message()).isEqualTo("io42");
        assertThat(checkedLambda.causeOption().get().exception().get()).isInstanceOf(IOException.class);
        assertThat(variable.get()).isEqualTo("f42");
        assertThat(checkedVariable.get()).isEqualTo("cf42");
        assertThat(viaValue.get()).isEqualTo("v42");
        assertThat(chained).isEqualTo(86);
    }

    @Test
    void shouldResolvePeekForEveryShapeOfArgument() {
        SEEN.clear();
        ok.peek(n -> SEEN.add("implicit" + n));
        ok.peek((Integer n) -> SEEN.add("explicit" + n));
        ok.peek(n -> { SEEN.add("block" + n); });
        ok.peek(OverloadResolutionTest::see);
        ok.peek(OverloadResolutionTest::overloadedSee);
        Outcome<Integer> checkedRef = ok.peek(OverloadResolutionTest::checkedSee);
        Outcome<Integer> checkedLambda = ok.peek(n -> { throw new IOException("p" + n); });
        Consumer<Object> c = o -> SEEN.add("c" + o);
        ok.peek(c);
        Outcome.CheckedConsumer<Object> cc = o -> SEEN.add("cc" + o);
        ok.peek(cc);
        Value<Integer> asValue = ok;
        asValue.peek(n -> SEEN.add("v" + n));
        StringBuilder sb = new StringBuilder();
        Outcome<Integer> chained = ok.peek(sb::append).peek(n -> sb.append(n)).peek(System.out::println);

        assertThat(SEEN).containsExactly("implicit42", "explicit42", "block42", "see42", "i42", "c42", "cc42", "v42");
        assertThat(checkedRef.causeOption().get().message()).isEqualTo("io42");
        assertThat(checkedLambda.causeOption().get().message()).isEqualTo("p42");
        assertThat(sb).hasToString("4242");
        assertThat(chained).isSameAs(ok);
    }
}
