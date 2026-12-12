package moze_intel.projecte.integration.gt;

/** True only while the host's native recipe callback is being evaluated against a reserved big batch. */
public interface PeBigProcessingState {
    boolean pe$bigBatchCommitted();
}
