package id.demo.waspada;

import java.util.List;
import java.util.function.Predicate;
import org.springframework.stereotype.Component;

@Component
class RiskPolicy {
    record Signals(long amount, int attempts) {}
    record Verdict(String decision, String reason) {}
    record Rule(Predicate<Signals> matches, Verdict result) {}

    // First match wins. A manual review must never override a hard block.
    private final List<Rule> rules = List.of(
            new Rule(s -> s.amount >= 25_000_000, new Verdict("BLOCK", "AMOUNT_LIMIT")),
            new Rule(s -> s.attempts >= 6, new Verdict("BLOCK", "VELOCITY_LIMIT")),
            new Rule(s -> s.amount >= 5_000_000, new Verdict("REVIEW", "HIGH_AMOUNT")),
            new Rule(s -> s.attempts >= 4, new Verdict("REVIEW", "RAPID_ATTEMPTS"))
    );

    Verdict evaluate(long amount, int attempts) {
        Signals input = new Signals(amount, attempts);
        return rules.stream().filter(rule -> rule.matches.test(input))
                .map(Rule::result).findFirst().orElse(new Verdict("ALLOW", "NORMAL"));
    }
}
