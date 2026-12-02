package mx.velian.angurgestion.quotation.dao.impl;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import mx.velian.angurgestion.auth.model.UserRole;
import mx.velian.angurgestion.quotation.dao.QuoteRepository;
import mx.velian.angurgestion.quotation.model.QuoteDetail;
import mx.velian.angurgestion.quotation.model.QuoteLine;
import mx.velian.angurgestion.quotation.model.QuoteProductOption;
import mx.velian.angurgestion.quotation.model.QuoteStatus;

@Repository
public class JdbcQuoteRepository implements QuoteRepository {
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final String HEADER_SELECT = """
            SELECT q.id, q.cliente_id, COALESCE(q.destinatario, c.nombre_razon_social, CONCAT('CLIENTE-', LPAD(q.id, GREATEST(4, LENGTH(q.id)), '0'))) AS cliente,
                   c.correo AS cliente_correo, c.telefono AS cliente_telefono,
                   q.vendedor_id, u.nombre AS vendedor, q.estado, q.observaciones,
                   q.emitida_en, q.total, v.id AS venta_id
            FROM cotizaciones q
            LEFT JOIN clientes c ON c.id = q.cliente_id
            JOIN usuarios u ON u.id = q.vendedor_id
            LEFT JOIN ventas v ON v.cotizacion_id = q.id
            """;
    private static final RowMapper<QuoteProductOption> PRODUCT_MAPPER = (rs, row) -> new QuoteProductOption(
            rs.getLong("id"), rs.getString("codigo"), rs.getString("nombre"), rs.getBigDecimal("precio_venta_actual"));
    private final JdbcTemplate jdbc;

    public JdbcQuoteRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public Optional<QuoteDetail> findById(long id, UserRole role, long userId) {
        StringBuilder sql = new StringBuilder(HEADER_SELECT).append(" WHERE q.id = ?");
        java.util.ArrayList<Object> args = new java.util.ArrayList<>();
        args.add(id);
        addScope(sql, args, role, userId);
        List<QuoteDetail> found = jdbc.query(sql.toString(), this::mapDetailHeader, args.toArray());
        if (found.isEmpty()) return Optional.empty();
        QuoteDetail header = found.get(0);
        List<QuoteLine> lines = jdbc.query("""
                SELECT producto_id, codigo_producto, nombre_producto, cantidad, precio_unitario, subtotal, iva
                FROM cotizacion_partidas WHERE cotizacion_id = ? ORDER BY id
                """, (rs, row) -> new QuoteLine(nullableLong(rs, "producto_id"), rs.getString("codigo_producto"),
                rs.getString("nombre_producto"), rs.getLong("cantidad"), rs.getBigDecimal("precio_unitario"),
                rs.getBigDecimal("subtotal"), rs.getBigDecimal("iva")), id);
        return Optional.of(new QuoteDetail(header.id(), header.clientId(), header.clientName(), header.clientEmail(),
                header.clientPhone(), header.sellerId(), header.sellerName(), header.status(), header.issuedAt(),
                header.observations(), header.total(), header.saleId(), lines));
    }

    @Override
    public List<QuoteProductOption> findActiveProducts() {
        return jdbc.query("""
                SELECT id, codigo, nombre, precio_venta_actual FROM productos
                WHERE activo = TRUE ORDER BY nombre
                """, PRODUCT_MAPPER);
    }

    @Override
    public Optional<QuoteProductOption> findActiveProduct(long id) {
        return jdbc.query("""
                SELECT id, codigo, nombre, precio_venta_actual FROM productos
                WHERE id = ? AND activo = TRUE
                """, PRODUCT_MAPPER, id).stream().findFirst();
    }

    @Override
    public long insertHeader(long sellerId, String observations, BigDecimal total, String recipient) {
        KeyHolder holder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO cotizaciones (vendedor_id, estado, observaciones, total, destinatario)
                    VALUES (?, 'CONVERTIDA_EN_VENTA', ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, sellerId);
            statement.setString(2, observations == null || observations.isBlank() ? null : observations.trim());
            statement.setBigDecimal(3, total);
            statement.setString(4, recipient == null || recipient.isBlank() ? null : recipient.trim());
            return statement;
        }, holder);
        Number id = holder.getKey();
        if (id == null) throw new IllegalStateException("No se pudo obtener el folio de la cotización.");
        return id.longValue();
    }

    @Override
    public void insertLine(long quoteId, long productId, String code, String name, long quantity,
                           BigDecimal unitPrice, BigDecimal subtotal, BigDecimal tax) {
        jdbc.update("""
                INSERT INTO cotizacion_partidas
                    (cotizacion_id, producto_id, codigo_producto, nombre_producto, cantidad, precio_unitario, subtotal, iva)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, quoteId, productId, code, name, quantity, unitPrice, subtotal, tax);
    }

    @Override
    public int changePendingStatus(long id, QuoteStatus next, UserRole role, long userId) {
        if (role == UserRole.ADMINISTRADOR) {
            return jdbc.update("UPDATE cotizaciones SET estado = ? WHERE id = ? AND estado = 'PENDIENTE'", next.name(), id);
        }
        return jdbc.update("""
                UPDATE cotizaciones SET estado = ?
                WHERE id = ? AND vendedor_id = ? AND estado = 'PENDIENTE'
                """, next.name(), id, userId);
    }

    @Override
    public void markAcceptedAsSold(long id) {
        jdbc.update("""
                UPDATE cotizaciones SET estado = 'CONVERTIDA_EN_VENTA'
                WHERE id = ? AND estado = 'ACEPTADA'
                """, id);
    }

    private QuoteDetail mapDetailHeader(ResultSet rs, int row) throws SQLException {
        return new QuoteDetail(rs.getLong("id"), nullableLong(rs, "cliente_id"), rs.getString("cliente"),
                rs.getString("cliente_correo"), rs.getString("cliente_telefono"), rs.getLong("vendedor_id"),
                rs.getString("vendedor"), QuoteStatus.valueOf(rs.getString("estado")), format(rs, "emitida_en"),
                rs.getString("observaciones"), rs.getBigDecimal("total"), nullableLong(rs, "venta_id"), List.of());
    }

    private static void addScope(StringBuilder sql, List<Object> args, UserRole role, long userId) {
        if (role == UserRole.VENDEDOR) { sql.append(" AND q.vendedor_id = ?"); args.add(userId); }
        else if (role != UserRole.ADMINISTRADOR && role != UserRole.SUPERVISOR_VENTAS) { sql.append(" AND 1 = 0"); }
    }

    private static String format(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column).toLocalDateTime().format(DATE_FORMAT);
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }
}
