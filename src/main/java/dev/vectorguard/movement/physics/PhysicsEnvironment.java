package dev.vectorguard.movement.physics;

/**
 * Everything the server controls that changes how a player moves: attributes, effects, abilities and
 * states the engine cannot simulate. The client learns about a change only after a round trip, so the
 * tracker keeps the old value usable until the client has acknowledged the new one.
 *
 * @param movementSpeed           movement_speed attribute without the sprint modifier (the client adds that itself)
 * @param jumpStrength            jump_strength attribute
 * @param gravity                 gravity attribute
 * @param stepHeight              step_height attribute
 * @param sneakingSpeed           sneaking_speed attribute
 * @param movementEfficiency      movement_efficiency attribute (soul speed)
 * @param scale                   scale attribute
 * @param jumpBoost               jump boost amplifier, -1 without the effect
 * @param levitation              levitation amplifier, -1 without the effect
 * @param slowFalling             has slow falling
 * @param unsupported             why the engine cannot judge the player in this state (riding...), or null
 * @param waterMovementEfficiency water_movement_efficiency attribute (depth strider)
 * @param dolphinsGrace           has dolphin's grace
 * @param mayFly                  allowed to fly (creative, or a plugin's allow-flight)
 * @param flySpeed                vanilla flying speed (0.05 by default; Bukkit reports it doubled)
 * @param canGlide                wears a working elytra
 * @param leatherBoots            can walk on powder snow
 * @param ultraWarm               the dimension makes lava flow faster (the Nether)
 */
public record PhysicsEnvironment(double movementSpeed, double jumpStrength, double gravity, double stepHeight,
                                 double sneakingSpeed, double movementEfficiency, double scale,
                                 int jumpBoost, int levitation, boolean slowFalling, String unsupported,
                                 double waterMovementEfficiency, boolean dolphinsGrace, boolean mayFly,
                                 float flySpeed, boolean canGlide, boolean leatherBoots, boolean ultraWarm) {

    public static final PhysicsEnvironment VANILLA = new PhysicsEnvironment(
        0.1F, 0.42F, 0.08D, 0.6D, 0.3D, 0.0D, 1.0D, -1, -1, false, null,
        0.0D, false, false, 0.05F, false, false, false);

    /** The sprint modifier is a 0.3 ADD_MULTIPLIED_TOTAL applied by the client in setSprinting. */
    public float speed(boolean sprinting) {
        return (float) (sprinting ? movementSpeed * (1.0D + 0.3F) : movementSpeed);
    }

    public float width() {
        return 0.6F * (float) scale;
    }

    /** Standing 1.8, crouching 1.5, swimming/gliding 0.6, all scaled. */
    public float height(boolean crouching) {
        return (crouching ? 1.5F : 1.8F) * (float) scale;
    }

    public float height(boolean crouching, boolean lying) {
        return lying ? 0.6F * (float) scale : height(crouching);
    }

    public float eyeHeight(boolean crouching, boolean lying) {
        return (lying ? 0.4F : crouching ? 1.27F : 1.62F) * (float) scale;
    }

    public PhysicsEnvironment withUnsupported(String reason) {
        return new PhysicsEnvironment(movementSpeed, jumpStrength, gravity, stepHeight, sneakingSpeed,
            movementEfficiency, scale, jumpBoost, levitation, slowFalling, reason, waterMovementEfficiency,
            dolphinsGrace, mayFly, flySpeed, canGlide, leatherBoots, ultraWarm);
    }

    public PhysicsEnvironment withJumpBoost(int amplifier) {
        return new PhysicsEnvironment(movementSpeed, jumpStrength, gravity, stepHeight, sneakingSpeed,
            movementEfficiency, scale, amplifier, levitation, slowFalling, unsupported, waterMovementEfficiency,
            dolphinsGrace, mayFly, flySpeed, canGlide, leatherBoots, ultraWarm);
    }

    public PhysicsEnvironment withFlight(boolean mayFly, float flySpeed) {
        return new PhysicsEnvironment(movementSpeed, jumpStrength, gravity, stepHeight, sneakingSpeed,
            movementEfficiency, scale, jumpBoost, levitation, slowFalling, unsupported, waterMovementEfficiency,
            dolphinsGrace, mayFly, flySpeed, canGlide, leatherBoots, ultraWarm);
    }

    public PhysicsEnvironment withGlide(boolean canGlide) {
        return new PhysicsEnvironment(movementSpeed, jumpStrength, gravity, stepHeight, sneakingSpeed,
            movementEfficiency, scale, jumpBoost, levitation, slowFalling, unsupported, waterMovementEfficiency,
            dolphinsGrace, mayFly, flySpeed, canGlide, leatherBoots, ultraWarm);
    }
}
