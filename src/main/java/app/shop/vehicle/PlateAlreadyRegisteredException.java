package app.shop.vehicle;

/** Plaka bu dükkânda başka bir araçta kayıtlı. Plaka dükkân içinde benzersizdir. */
public class PlateAlreadyRegisteredException extends RuntimeException {

    private final transient Vehicle existing;

    public PlateAlreadyRegisteredException(Vehicle existing) {
        super("Plaka kayıtlı: " + existing.getPlate());
        this.existing = existing;
    }

    /** Plakanın kayıtlı olduğu araç. */
    public Vehicle existing() {
        return existing;
    }

}
