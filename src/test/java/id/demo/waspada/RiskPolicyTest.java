package id.demo.waspada;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.junit.jupiter.api.Assertions.assertEquals;

class RiskPolicyTest {
    @ParameterizedTest
    @CsvSource({
        "4999999,  3, ALLOW,  NORMAL",
        "5000000,  1, REVIEW, HIGH_AMOUNT",
        "24999999, 5, REVIEW, HIGH_AMOUNT",
        "25000000, 1, BLOCK,  AMOUNT_LIMIT",
        "100,      4, REVIEW, RAPID_ATTEMPTS",
        "100,      5, REVIEW, RAPID_ATTEMPTS",
        "5000000,  6, BLOCK,  VELOCITY_LIMIT",
        "25000000, 6, BLOCK,  AMOUNT_LIMIT"
    })
    void appliesOrderedThresholds(long amount, int attempts, String decision, String reason) {
        assertEquals(new RiskPolicy.Verdict(decision, reason), new RiskPolicy().evaluate(amount, attempts));
    }
}
