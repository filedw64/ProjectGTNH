package moze_intel.projecte.integration.gt;

import java.math.BigInteger;
import java.util.List;

/** Coordinates reversible resource reservations. All rollback participants run even if one fails. */
public final class PeInputReservation {
    public interface Resource {
        boolean reserve(BigInteger amount);
        void rollback();
        void commit();
    }
    private final List<? extends Resource> resources;
    public PeInputReservation(List<? extends Resource> resources) { this.resources = resources; }
    public boolean reserve(BigInteger[] debit) {
        if (debit.length != resources.size()) throw new IllegalArgumentException("Debit vector mismatch");
        try {
            for (int i = 0; i < debit.length; i++) {
                if (!resources.get(i).reserve(debit[i])) { rollback(); return false; }
            }
            return true;
        } catch (RuntimeException failure) {
            try { rollback(); } catch (RuntimeException rollback) { failure.addSuppressed(rollback); }
            throw failure;
        }
    }
    public void rollback() {
        RuntimeException first = null;
        for (int i = resources.size() - 1; i >= 0; i--) {
            try { resources.get(i).rollback(); }
            catch (RuntimeException failure) { if (first == null) first = failure; else first.addSuppressed(failure); }
        }
        if (first != null) throw first;
    }
    public void commit() { for (Resource resource : resources) resource.commit(); }
}
