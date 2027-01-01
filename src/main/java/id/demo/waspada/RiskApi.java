package id.demo.waspada;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/checks")
class RiskApi {
    record Review(@NotNull @Pattern(regexp = "ALLOW|BLOCK") String outcome,
                  @NotBlank @Size(max = 240) String note) {}

    private final RiskService service;

    RiskApi(RiskService service) {
        this.service = service;
    }

    @PostMapping(value = "/{id}", consumes = "application/json")
    RiskService.Check assess(@PathVariable UUID id, @RequestBody @Valid Payment payment) {
        return service.assess(id, payment);
    }

    @GetMapping("/{id}")
    RiskService.Check get(@PathVariable UUID id) { return service.get(id); }

    @GetMapping
    List<RiskService.Check> list(@RequestParam(defaultValue = "false") boolean queue) {
        return service.list(queue);
    }

    @PostMapping(value = "/{id}/review", consumes = "application/json")
    RiskService.Check review(@PathVariable UUID id, @RequestBody @Valid Review review, Principal principal) {
        return service.review(id, review.outcome(), review.note(), principal.getName());
    }
}
