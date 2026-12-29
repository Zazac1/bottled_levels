package fr.zazac1.bottledlevels;

/** Pure, server-independent rules for transferring whole experience levels. */
public final class LevelTransferService {
    private LevelTransferService() {
    }

    public static Transfer deposit(int playerLevels, int storedLevels, int capacity) {
        if (!isValidNonNegative(playerLevels) || !isValidNonNegative(storedLevels) || capacity < 1) {
            return Transfer.rejected(playerLevels, storedLevels);
        }

        // A bottle may legitimately contain more than a later-lowered capacity.
        int space = storedLevels >= capacity ? 0 : capacity - storedLevels;
        int moved = Math.min(playerLevels, space);
        return new Transfer(playerLevels - moved, storedLevels + moved, moved, true);
    }

    public static Transfer withdraw(int playerLevels, int storedLevels) {
        if (!isValidNonNegative(playerLevels) || !isValidNonNegative(storedLevels)
                || storedLevels > Integer.MAX_VALUE - playerLevels) {
            return Transfer.rejected(playerLevels, storedLevels);
        }
        return new Transfer(playerLevels + storedLevels, 0, storedLevels, true);
    }

    private static boolean isValidNonNegative(int value) {
        return value >= 0;
    }

    public static final class Transfer {
        private final int playerLevelsAfter;
        private final int storedLevelsAfter;
        private final int movedLevels;
        private final boolean valid;

        public Transfer(int playerLevelsAfter, int storedLevelsAfter, int movedLevels, boolean valid) {
            this.playerLevelsAfter = playerLevelsAfter;
            this.storedLevelsAfter = storedLevelsAfter;
            this.movedLevels = movedLevels;
            this.valid = valid;
        }

        static Transfer rejected(int playerLevels, int storedLevels) {
            return new Transfer(playerLevels, storedLevels, 0, false);
        }

        public int playerLevelsAfter() { return playerLevelsAfter; }
        public int storedLevelsAfter() { return storedLevelsAfter; }
        public int movedLevels() { return movedLevels; }
        public boolean valid() { return valid; }

        public boolean changed() {
            return valid && movedLevels > 0;
        }
    }
}
