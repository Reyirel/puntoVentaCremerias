package com.cremerias.puntoventa.model;

/**
 * Un retiro de caja para pagarle a un proveedor. Se guarda en el concepto del movimiento («Pago a proveedor: Lala ·
 * Nota 123»), así se lee igual en el ticket, en el historial y en las cajas que aún no se actualizan.
 *
 * @param proveedor nulo si solo se anotó «Pago a proveedor»
 * @param nota      número de la nota o factura; nulo si no se escribió
 */
public record PagoProveedor(String proveedor, String nota) {

    public static final String CONCEPTO = "Pago a proveedor";
    private static final String NOTA = " · Nota ";

    public String concepto() {
        return CONCEPTO + (proveedor == null ? "" : ": " + proveedor) + (nota == null ? "" : NOTA + nota);
    }

    public static PagoProveedor de(String proveedor, String nota) {
        return new PagoProveedor(limpio(proveedor), limpio(nota));
    }

    /** Lee el concepto; nulo si el movimiento no es un pago a proveedor. */
    public static PagoProveedor leer(String concepto) {
        if (concepto == null || !concepto.startsWith(CONCEPTO)) {
            return null;
        }
        String resto = concepto.substring(CONCEPTO.length());
        int n = resto.lastIndexOf(NOTA);
        String nota = n < 0 ? null : resto.substring(n + NOTA.length());
        String quien = n < 0 ? resto : resto.substring(0, n);
        return de(quien.startsWith(":") ? quien.substring(1) : quien, nota);
    }

    private static String limpio(String t) {
        return t == null || t.isBlank() ? null : t.strip();
    }
}
