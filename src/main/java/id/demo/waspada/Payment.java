package id.demo.waspada;

import jakarta.validation.constraints.*;

record Payment(
        @NotNull @Pattern(regexp = "[0-9]{6}") String fromAccount,
        @NotNull @Pattern(regexp = "[0-9]{6}") String toAccount,
        @Positive @Max(1_000_000_000) long amount) {

    @AssertTrue(message = "Rekening asal dan tujuan harus berbeda")
    public boolean isDistinct() {
        return fromAccount == null || !fromAccount.equals(toAccount);
    }
}
