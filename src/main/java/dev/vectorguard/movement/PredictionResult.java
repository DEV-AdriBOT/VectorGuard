package dev.vectorguard.movement;

/**
 * The outcome of predicting one movement packet.
 *
 * @param judged            false while the engine cannot vouch for its prediction (grace after a
 *                          resync, unsupported state, desynced blocks nearby); checks ignore these
 * @param offset            distance between the closest legitimate prediction and the client's position
 * @param horizontalOffset  horizontal part of the offset, signed: positive when the client went further than possible
 * @param verticalOffset    client y minus predicted y
 * @param tolerance         offset the engine accepts for this packet (threshold plus uncertainty)
 * @param hasPosition       the packet carried a position (otherwise the client moved less than 2.0E-4)
 * @param clientOnGround    on-ground flag the client sent
 * @param predictedOnGround on-ground state of the chosen prediction
 * @param input             the input of the chosen prediction, e.g. "WA+jump+sprint"
 * @param diagnosis         on a failed prediction, the likely cheat ("speed", "fly", "noslow"...); else null
 * @param skipReason        why the packet was not judged, or null
 * @param simulations       candidate simulations run for this packet
 * @param nanos             time spent predicting this packet
 * @param landedFallDistance fall distance the prediction landed with this tick (vanilla's fall damage input), else 0
 * @param settling          the engine resynced recently (teleport, setback, leaving water...) and is re-learning velocity
 * @param groundBelow       a collision box lies right under the feet at the reported position
 * @param falling           the predicted movement this tick goes down
 * @param trace             what the client did against what was predicted, for flag details
 */
public record PredictionResult(boolean judged, double offset, double horizontalOffset, double verticalOffset,
                               double tolerance, boolean hasPosition, boolean clientOnGround, boolean predictedOnGround,
                               String input, String diagnosis, String skipReason, int simulations, long nanos,
                               double landedFallDistance, boolean settling, boolean groundBelow, boolean falling, String trace) {

    public boolean failed() {
        return judged && offset > tolerance;
    }

    public static PredictionResult skipped(String reason, boolean clientOnGround) {
        return new PredictionResult(false, 0.0D, 0.0D, 0.0D, 0.0D, false, clientOnGround, clientOnGround,
            "-", null, reason, 0, 0L, 0.0D, true, clientOnGround, false, "");
    }
}
