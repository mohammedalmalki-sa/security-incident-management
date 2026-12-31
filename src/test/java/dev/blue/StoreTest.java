package dev.blue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class StoreTest {
    @TempDir Path dir;
    @Test void lifecycleAndEvidence() throws Exception {
        Store s=new Store(dir.resolve("cases.db"));
        long id=s.create("Suspicious sign-in",Store.Severity.HIGH,"Synthetic lab event");
        assertEquals(Store.Status.OPEN,s.get(id).status());
        assertEquals(1,s.openCount());
        s.transition(id,Store.Status.TRIAGED,"Validated signal");
        s.transition(id,Store.Status.INVESTIGATING,"Review logs");
        s.evidence(id,"sha256:synthetic-example","Lab-only artifact reference");
        s.transition(id,Store.Status.CONTAINED,"Simulated containment documented");
        s.transition(id,Store.Status.CLOSED,"Verified recovery");
        assertEquals(0,s.openCount());
        assertEquals(6,s.audit(id).size());
    }
    @Test void invalidTransitionLeavesNoAudit()throws Exception{
        Store s=new Store(dir.resolve("cases.db"));
        long id=s.create("Case",Store.Severity.LOW,"Synthetic");
        assertThrows(IllegalArgumentException.class,()->s.transition(id,Store.Status.CONTAINED,"Skipped stages"));
        assertEquals(1,s.audit(id).size());
        assertEquals(Store.Status.OPEN,s.get(id).status());
    }
    @Test void preparedStatementsAndEscaping()throws Exception{
        Store s=new Store(dir.resolve("cases.db"));
        String title="'; DROP TABLE incidents; --";
        long id=s.create(title,Store.Severity.MEDIUM,"<script>example</script>");
        assertEquals(title,s.get(id).title());
        assertEquals("&lt;script&gt;example&lt;/script&gt;",App.h("<script>example</script>"));
        assertEquals(1,s.list().size());
    }
    @Test void rejectsMissingTitle()throws Exception{
        Store s=new Store(dir.resolve("cases.db"));
        assertThrows(IllegalArgumentException.class,()->s.create(" ",Store.Severity.LOW,"Test"));
        assertEquals(0,s.openCount());
    }
}
