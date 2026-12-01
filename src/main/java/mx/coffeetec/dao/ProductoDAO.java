package mx.coffeetec.dao;

import mx.coffeetec.conexion.ConexionDB;
import mx.coffeetec.pojo.Producto;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;

/** Solo acceso a datos: no maneja peticiones ni respuestas HTTP. */
public class ProductoDAO {

    private static final String COLUMNAS =
            "id_producto, id_categoria, nombre, descripcion, "
            + "precio, url_imagen, stock, activo, fecha_creacion";

    /** GET /api/productos */
    public List<Producto> listar(boolean publico) throws SQLException {
        String filtro = publico
                ? " WHERE activo AND EXISTS (SELECT 1 FROM categoria c WHERE c.id_categoria = producto.id_categoria AND c.activo)"
                : "";
        String sql = "SELECT " + COLUMNAS + " FROM producto" + filtro + " ORDER BY id_producto";
        List<Producto> productos = new ArrayList<>();

        try (Connection conn = ConexionDB.getConexion();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                productos.add(mapearProducto(rs));
            }
        }
        return productos;
    }
    
/** GET: buscar un producto por su ID */
public Producto buscarPorId(long id) throws SQLException {
    String sql = "SELECT " + COLUMNAS
            + " FROM producto WHERE id_producto = ?";

    try (Connection conn = ConexionDB.getConexion();
         PreparedStatement ps = conn.prepareStatement(sql)) {

        ps.setLong(1, id);

        try (ResultSet rs = ps.executeQuery()) {
            return rs.next() ? mapearProducto(rs) : null;
        }
    }
}


    /** POST /api/productos */
    public Producto insertar(Producto producto) throws SQLException {
        String sql = "INSERT INTO producto "
                + "(id_categoria, nombre, descripcion, precio, url_imagen, stock, activo) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING " + COLUMNAS;

        try (Connection conn = ConexionDB.getConexion();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, producto.getIdCategoria());
            ps.setString(2, producto.getNombre().trim());
            ps.setString(3, producto.getDescripcion());
            ps.setBigDecimal(4, producto.getPrecio());
            ps.setString(5, producto.getUrlImagen());
            ps.setInt(6, producto.getStock());
            ps.setBoolean(7, !Boolean.FALSE.equals(producto.getActivo()));

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapearProducto(rs);
                }
            }
        }
        throw new SQLException("El INSERT no devolvio el producto creado");
    }

    /** PUT /api/productos/{id}: actualizacion completa. */
    public Producto actualizar(long id, Producto producto) throws SQLException {
        String sql = "UPDATE producto SET "
                + "id_categoria = ?, nombre = ?, descripcion = ?, "
                + "precio = ?, url_imagen = ?, stock = ?, activo = ? "
                + "WHERE id_producto = ? AND stock = ? RETURNING " + COLUMNAS;

        try (Connection conn = ConexionDB.getConexion();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, producto.getIdCategoria());
            ps.setString(2, producto.getNombre().trim());
            ps.setString(3, producto.getDescripcion());
            ps.setBigDecimal(4, producto.getPrecio());
            ps.setString(5, producto.getUrlImagen());
            ps.setInt(6, producto.getStock());
            ps.setBoolean(7, producto.getActivo());
            ps.setLong(8, id);
            ps.setInt(9, producto.getStockEsperado() == null ? producto.getStock() : producto.getStockEsperado());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return mapearProducto(rs);
            }
            verificarVigencia(conn, id);
            return null;
        }
    }

    /** PATCH /api/productos/{id}: solo nombre, precio o stock. */
    public Map<String, Object> actualizarParcial(long id, Map<String, Object> cambios, Integer stockEsperado)
            throws SQLException {
        if (cambios == null || cambios.isEmpty()) {
            throw new IllegalArgumentException("No se recibieron cambios");
        }

        StringJoiner asignaciones = new StringJoiner(", ");
        List<Object> valores = new ArrayList<>();

        for (Map.Entry<String, Object> cambio : cambios.entrySet()) {
            // Nunca se concatena una columna enviada por el cliente.
            switch (cambio.getKey()) {
                case "nombre":
                    asignaciones.add("nombre = ?");
                    break;
                case "precio":
                    asignaciones.add("precio = ?");
                    break;
                case "stock":
                    asignaciones.add("stock = ?");
                    break;
                default:
                    throw new IllegalArgumentException(
                            "Campo no permitido: " + cambio.getKey());
            }
            valores.add(cambio.getValue());
        }

        String sql = "UPDATE producto SET " + asignaciones
                + " WHERE id_producto = ? " + (stockEsperado == null ? "" : "AND stock = ? ")
                + "RETURNING id_producto, nombre, precio, stock";

        try (Connection conn = ConexionDB.getConexion();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < valores.size(); i++) {
                ps.setObject(i + 1, valores.get(i));
            }
            ps.setLong(valores.size() + 1, id);
            if (stockEsperado != null) ps.setInt(valores.size() + 2, stockEsperado);

            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    if (stockEsperado != null) verificarVigencia(conn, id);
                    return null;
                }
                Map<String, Object> resultado = new LinkedHashMap<>();
                resultado.put("idProducto", rs.getLong("id_producto"));
                resultado.put("nombre", rs.getString("nombre"));
                resultado.put("precio", rs.getBigDecimal("precio"));
                resultado.put("stock", rs.getInt("stock"));
                return resultado;
            }
        }
    }

    /** DELETE /api/productos/{id}. El trigger de PostgreSQL guarda el respaldo. */
    public Map<String, Object> eliminar(long id) throws SQLException {
        String sql = "DELETE FROM producto WHERE id_producto = ? "
                + "RETURNING id_producto, nombre";

        try (Connection conn = ConexionDB.getConexion();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                Map<String, Object> resultado = new LinkedHashMap<>();
                resultado.put("mensaje", "Producto eliminado correctamente");
                resultado.put("idProducto", rs.getLong("id_producto"));
                resultado.put("nombre", rs.getString("nombre"));
                return resultado;
            }
        }
    }

    private void verificarVigencia(Connection conn, long id) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM producto WHERE id_producto = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) throw new mx.coffeetec.operacion.OperacionError(409, "El stock cambió. Actualiza el producto antes de guardar");
            }
        }
    }

    private Producto mapearProducto(ResultSet rs) throws SQLException {
        Producto producto = new Producto();
        producto.setIdProducto(rs.getLong("id_producto"));
        producto.setIdCategoria(rs.getLong("id_categoria"));
        producto.setNombre(rs.getString("nombre"));
        producto.setDescripcion(rs.getString("descripcion"));
        producto.setPrecio(rs.getBigDecimal("precio"));
        producto.setUrlImagen(rs.getString("url_imagen"));
        producto.setStock(rs.getInt("stock"));
        producto.setActivo(rs.getBoolean("activo"));
        producto.setFechaCreacion(rs.getObject("fecha_creacion", OffsetDateTime.class));
        return producto;
    }
}
