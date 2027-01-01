package id.demo.waspada;

import java.time.Instant;
import java.util.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class RiskService {
    record Check(UUID id, String sender, String recipient, long amount, int attempts, String reason,
                 String decision, Instant createdAt, String analyst, String note, Instant reviewedAt) {}

    private static final String SELECT = """
            select c.*, r.analyst, r.note, r.reviewed_at
            from checks c left join reviews r on c.id=r.check_id
            """;
    private final RedisScript<Long> counter =
            RedisScript.of(new ClassPathResource("velocity.lua"), Long.class);
    private final JdbcClient db;
    private final StringRedisTemplate redis;
    private final RiskPolicy policy;

    RiskService(JdbcClient db, StringRedisTemplate redis, RiskPolicy policy) {
        this.db = db;
        this.redis = redis;
        this.policy = policy;
    }

    Check get(UUID id) {
        return db.sql(SELECT + " where c.id=?").param(id).query(Check.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "ID belum terdaftar"));
    }

    List<Check> list(boolean queue) {
        String filter = queue ? " where c.decision='REVIEW' order by c.created_at" : " order by c.created_at desc";
        return db.sql(SELECT + filter + " limit 50").query(Check.class).list();
    }

    @Transactional
    public Check assess(UUID id, Payment p) {
        int inserted = db.sql("""
                insert into checks(id, sender, recipient, amount)
                values (?,?,?,?) on conflict (id) do nothing
                """).params(id, p.fromAccount(), p.toAccount(), p.amount()).update();
        if (inserted == 0) {
            Check saved = get(id);
            if (!new Payment(saved.sender(), saved.recipient(), saved.amount()).equals(p)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "ID sudah digunakan untuk data lain");
            }
            return saved;
        }

        int attempts;
        try {
            Long count = redis.execute(counter, List.of("velocity:" + p.fromAccount()), id.toString());
            attempts = Math.toIntExact(Objects.requireNonNull(count));
        } catch (DataAccessException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Penghitung risiko tidak tersedia");
        }
        var result = policy.evaluate(p.amount(), attempts);
        db.sql("update checks set attempts=?, decision=?, reason=? where id=?")
                .params(attempts, result.decision(), result.reason(), id).update();
        return get(id);
    }

    @Transactional
    public Check review(UUID id, String outcome, String note, String analyst) {
        int updated = db.sql("update checks set decision=? where id=? and decision='REVIEW'")
                .params(outcome, id).update();
        if (updated == 0) {
            get(id); // Distinguish a missing case from a completed one.
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Kasus tidak dalam antrean");
        }
        db.sql("insert into reviews(check_id, outcome, note, analyst) values (?,?,?,?)")
                .params(id, outcome, note.strip(), analyst).update();
        return get(id);
    }
}
