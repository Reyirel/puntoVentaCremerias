package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.service.InventarioSucursalService.FilaDetallada;
import com.cremerias.puntoventa.service.InventarioSucursalService.Precio;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.ui.componentes.CampoDinero;
import com.cremerias.puntoventa.ui.componentes.CampoMotivo;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Dinero;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** «Cambiar precio»: el de lo que ya está en la tienda, que la caja cobra desde la siguiente venta. */
final class DialogoPrecioEnTienda {

    private DialogoPrecioEnTienda() {
    }

    /** @param todas las sucursales, para poder cambiarlo de una vez en todas */
    static void mostrar(AdminContexto a, FilaDetallada f, List<Sucursal> todas, Runnable alTerminar) {
        ProductoCatalogo p = f.fila().producto();
        Dialogo d = new Dialogo("Cambiar precio", p.nombre() + " · " + f.sucursal().nombre(), "mdi2t-tag-outline",
                Dialogo.Tono.ACENTO);
        d.setPrefWidth(480);
        Map<Precio, CampoDinero> campos = new LinkedHashMap<>();
        Map<Precio, Formulario.Campo> marcos = new LinkedHashMap<>();
        VBox lista = new VBox(14);
        for (Precio precio : f.fila().precios()) {
            CampoDinero campo = new CampoDinero().normal();
            campo.setCentavos(precio.precioCentavos());
            campo.setAccessibleText("Precio de " + precio.presentacion().nombreClaro());
            Formulario.Campo marco = Formulario.campo(precio.presentacion().nombreClaro(), campo)
                    .ayuda(loQueGana(precio, precio.precioCentavos(), f.costoPromedioCentavos()));
            campo.textProperty().addListener((o, x, y) -> {
                marco.setError(null);
                marco.ayuda(loQueGana(precio, campo.centavosOCero(), f.costoPromedioCentavos()));
            });
            campos.put(precio, campo);
            marcos.put(precio, marco);
            lista.getChildren().add(marco);
        }
        CheckBox enTodas = new CheckBox("Cambiarlo también en las demás sucursales");
        enTodas.setWrapText(true);
        List<Node> contenido = new ArrayList<>(List.of(lista));
        if (todas.size() > 1) {
            contenido.add(enTodas);
        }
        CampoMotivo motivo = new CampoMotivo(CampoMotivo.DE_PRECIO);
        motivo.campo().setId("precio-motivo");
        Formulario.Campo marcoMotivo = Formulario.campo("¿Por qué cambia?", motivo);
        motivo.campo().textProperty().addListener((o, x, y) -> marcoMotivo.setError(null));
        contenido.add(marcoMotivo);
        contenido.add(Ui.texto("Vale para todo lo que ya tiene, desde la siguiente venta. Lo ya cobrado no cambia.",
                "campo-ayuda"));
        d.setContenido(contenido.toArray(Node[]::new));

        Object[] revisados = {null};
        Runnable guardar = () -> {
            Map<String, Long> nuevos = new LinkedHashMap<>();
            for (Map.Entry<Precio, CampoDinero> e : campos.entrySet()) {
                long nuevo = e.getValue().centavosOCero();
                if (nuevo <= 0) {
                    marcos.get(e.getKey()).setError("Escribe el precio.");
                    e.getValue().requestFocus();
                    return;
                }
                // Con lo demás en «todas» solo viaja lo que se tocó: cada tienda conserva sus otros precios.
                if (nuevo != e.getKey().precioCentavos() || enTodas.isSelected() && campos.size() == 1) {
                    nuevos.put(e.getKey().presentacion().id(), nuevo);
                }
            }
            if (nuevos.isEmpty()) {
                d.mostrarError("Es el mismo precio que ya tiene. Escribe el nuevo.");
                return;
            }
            if (motivo.texto().isEmpty()) {
                marcoMotivo.setError("Escribe por qué, o toca uno de los de abajo.");
                motivo.campo().requestFocus();
                return;
            }
            Precio raro = campos.entrySet().stream().filter(e -> e.getKey().precioCentavos() > 0
                    && e.getValue().centavosOCero() >= e.getKey().precioCentavos() * 5).map(Map.Entry::getKey).findFirst()
                    .orElse(null);
            if (raro != null && !nuevos.equals(revisados[0])) {
                revisados[0] = nuevos;
                d.mostrarError("¿Está bien el precio? Era " + Dinero.formatear(raro.precioCentavos()) + " y pusiste "
                        + Dinero.formatear(campos.get(raro).centavosOCero())
                        + ". Si es correcto, pulsa «Cambiar precio» otra vez.");
                return;
            }
            List<Sucursal> donde = enTodas.isSelected() ? todas : List.of(f.sucursal());
            d.enviar(() -> SurtidoService.bajoCosto(p, nuevos, a.admin().precioEnTienda().costoMayor(p.id(), donde)),
                    pierde -> {
                        if (pierde.isEmpty()) {
                            aplicar(a, d, p, donde, nuevos, motivo.texto(), alTerminar);
                        } else {
                            d.marcarCambios(); // lo escrito sigue sin guardar
                            DialogoConfirmacion.mostrar(a.dialogos(), "¿Vender en menos de lo que costó?",
                                    "Con este precio pierdes dinero:\n\n• " + String.join("\n• ", pierde), "Cambiarlo así",
                                    true, () -> aplicar(a, d, p, donde, nuevos, motivo.texto(), alTerminar));
                        }
                    });
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Cambiar precio", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        CampoDinero primero = campos.values().iterator().next();
        d.setFocoInicial(primero);
        d.vigilarCambios(lista);
        a.dialogos().mostrar(d);
    }

    /** «Ahora $150.00 · te costó $93.30 · ganas $56.70», con lo que se va escribiendo. */
    private static String loQueGana(Precio p, long nuevo, long costoBase) {
        String texto = "Ahora " + Dinero.formatear(p.precioCentavos());
        if (costoBase <= 0) {
            return texto;
        }
        long costo = costo(p, costoBase);
        texto += " · te costó " + Dinero.formatear(costo);
        return nuevo <= 0 ? texto : texto + (nuevo < costo ? " · pierdes " : " · ganas ") + Dinero.formatear(Math.abs(nuevo - costo));
    }

    /** Lo que costó esa presentación (una caja de 12 cuesta doce piezas). */
    static long costo(Precio p, long costoBase) {
        return p.presentacion().factor().multiply(java.math.BigDecimal.valueOf(costoBase))
                .setScale(0, java.math.RoundingMode.HALF_UP).longValue();
    }

    private static void aplicar(AdminContexto a, Dialogo d, ProductoCatalogo p, List<Sucursal> donde,
                                Map<String, Long> nuevos, String motivo, Runnable alTerminar) {
        d.enviar(() -> a.admin().precioEnTienda().cambiar(p, donde, nuevos, motivo, a.usuario()), cambiadas -> {
            d.cerrar();
            if (cambiadas.isEmpty()) {
                a.avisos().exito(p.nombre() + " ya tenía ese precio.");
            } else {
                a.ctx().sincronizador().revisarAhora();
                a.avisos().exito(p.nombre() + ": precio nuevo en " + (cambiadas.size() == 1 ? cambiadas.getFirst().nombre()
                        : Texto.plural(cambiadas.size(), "sucursal", "sucursales"))
                        + (a.ctx().sincronizador().enLinea() ? "."
                        : ". Sin internet: las otras cajas lo cobran cuando vuelva."));
            }
            alTerminar.run();
        });
    }
}
