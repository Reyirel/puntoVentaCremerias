package com.cremerias.puntoventa.sync;

/**
 * La nube aceptó al usuario, pero no conoce esta computadora (se rehízo o se limpió) y aquí hay datos de
 * antes. Juntarlos o empezar con los de la nube lo decide un administrador; mientras, no cambia nada.
 */
public class DatosPorDecidir extends ErrorNube {

    private final boolean administrador;
    private final String loQueHay;

    /**
     * @param administrador el usuario con que se quiso conectar es administrador en la nube: puede decidir
     * @param loQueHay lo que tiene esta computadora, en palabras («2 productos, 3 compras y 0 ventas»)
     */
    public DatosPorDecidir(boolean administrador, String loQueHay) {
        super(409, "Esta computadora tiene datos de antes que la nube no conoce. Un administrador de la nube tiene que "
                + "entrar aquí y decidir qué hacer con ellos.");
        this.administrador = administrador;
        this.loQueHay = loQueHay;
    }

    public boolean administrador() {
        return administrador;
    }

    public String loQueHay() {
        return loQueHay;
    }
}
