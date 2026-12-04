package com.example.protege.copilot.analysis;

import com.example.protege.copilot.llm.Json;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A relational schema as RIGOR reads it (RIGOR app.py: load_schema_from_json,
 * normalize_column, fix_date_type), from RIGOR's JSON (both of its forms) or from SQL DDL.
 * ETL columns (s_…) are dropped at load time, as in RIGOR. Pure Java; no database access.
 */
public final class RigorSchema {

    public static final String XSD = "http://www.w3.org/2001/XMLSchema#";

    /** RIGOR's SQL_TO_XSD; anything else is xsd:string. */
    private static final Map<String, String> SQL_TO_XSD = new HashMap<>();
    static {
        for (String t : new String[]{"INTEGER", "INT", "SMALLINT", "BIGINT"}) SQL_TO_XSD.put(t, XSD + "integer");
        for (String t : new String[]{"TINYINT", "BOOLEAN", "BOOL"}) SQL_TO_XSD.put(t, XSD + "boolean");
        SQL_TO_XSD.put("FLOAT", XSD + "float");
        SQL_TO_XSD.put("DOUBLE", XSD + "double");
        SQL_TO_XSD.put("DECIMAL", XSD + "decimal");
        SQL_TO_XSD.put("NUMERIC", XSD + "decimal");
        for (String t : new String[]{"TEXT", "VARCHAR", "CHAR", "CLOB"}) SQL_TO_XSD.put(t, XSD + "string");
        SQL_TO_XSD.put("TIMESTAMP", XSD + "dateTime");
        SQL_TO_XSD.put("DATETIME", XSD + "dateTime");
        SQL_TO_XSD.put("DATE", XSD + "date");
        SQL_TO_XSD.put("TIME", XSD + "time");
        SQL_TO_XSD.put("BLOB", XSD + "base64Binary");
    }
    private static final Set<String> ETL_EXACT = new HashSet<>(Arrays.asList(
            "s_ColLineage", "s_Generation", "s_GUID", "s_Lineage"));

    public static final class ForeignKey {
        private final String column;
        private final String referencesTable;
        private final String referencesColumn;
        public ForeignKey(String column, String referencesTable, String referencesColumn) {
            this.column = column;
            this.referencesTable = referencesTable;
            this.referencesColumn = referencesColumn;
        }
        public String column() { return column; }
        public String referencesTable() { return referencesTable; }
        public String referencesColumn() { return referencesColumn; }
    }

    public static final class Column {
        private final String name;
        private final String sqlType;
        private final String xsdType;
        private final Boolean nullable;
        private final boolean unique;
        private final boolean primaryKey;
        Column(String name, String sqlType, String xsdType, Boolean nullable, boolean unique, boolean primaryKey) {
            this.name = name;
            this.sqlType = sqlType;
            this.xsdType = xsdType;
            this.nullable = nullable;
            this.unique = unique;
            this.primaryKey = primaryKey;
        }
        public String name() { return name; }
        public String sqlType() { return sqlType; }
        /** Full XSD IRI, after RIGOR's date/time correction. */
        public String xsdType() { return xsdType; }
        /** True, false, or null when the schema does not say. */
        public Boolean nullable() { return nullable; }
        public boolean unique() { return unique; }
        public boolean primaryKey() { return primaryKey; }
    }

    public static final class Table {
        private final String name;
        private final Map<String, Column> columns;
        private final List<ForeignKey> foreignKeys;
        Table(String name, Map<String, Column> columns, List<ForeignKey> foreignKeys) {
            this.name = name;
            this.columns = Collections.unmodifiableMap(columns);
            this.foreignKeys = Collections.unmodifiableList(foreignKeys);
        }
        public String name() { return name; }
        /** In source order. */
        public Map<String, Column> columns() { return columns; }
        public List<ForeignKey> foreignKeys() { return foreignKeys; }
    }

    private final Map<String, Table> tables;
    private final List<String> warnings;
    private final String format;

    private RigorSchema(Map<String, Table> tables, List<String> warnings, String format) {
        this.tables = Collections.unmodifiableMap(tables);
        this.warnings = Collections.unmodifiableList(warnings);
        this.format = format;
    }

    /** Tables in source order. */
    public Map<String, Table> tables() { return tables; }
    /** What could not be read (unknown statements, foreign keys to missing tables, …). */
    public List<String> warnings() { return warnings; }
    /** "JSON" or "SQL DDL". */
    public String format() { return format; }

    public int columnCount() {
        int count = 0;
        for (Table table : tables.values()) count += table.columns().size();
        return count;
    }

    public int foreignKeyCount() {
        int count = 0;
        for (Table table : tables.values()) count += table.foreignKeys().size();
        return count;
    }

    /** Reads RIGOR JSON when the text starts with '{', SQL DDL otherwise. */
    public static RigorSchema parse(String text) {
        String trimmed = text == null ? "" : text.trim();
        if (trimmed.isEmpty()) throw new IllegalArgumentException("The schema input is empty.");
        return trimmed.startsWith("{") ? fromJson(trimmed) : fromDdl(trimmed);
    }

    // ------------------------------------------------------------------ JSON

    /**
     * RIGOR's JSON: {"Table": {"columns": {"col": "TYPE" | {...}}, "foreign_keys": [...]}} or the
     * flat form {"Table": {"col": "TYPE"}}.
     */
    public static RigorSchema fromJson(String text) {
        Object root;
        try {
            root = Json.parse(text);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("The schema is not valid JSON: " + e.getMessage());
        }
        if (!(root instanceof Map)) throw new IllegalArgumentException("The schema JSON must be an object of tables.");
        Map<String, Table> tables = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>();
        for (Map.Entry<?, ?> entry : ((Map<?, ?>) root).entrySet()) {
            String tableName = String.valueOf(entry.getKey());
            Object value = entry.getValue();
            Map<?, ?> rawColumns;
            List<?> rawFks;
            if (value instanceof Map && ((Map<?, ?>) value).containsKey("columns")) {
                Object cols = ((Map<?, ?>) value).get("columns");
                rawColumns = cols instanceof Map ? (Map<?, ?>) cols : Collections.emptyMap();
                Object fks = ((Map<?, ?>) value).get("foreign_keys");
                rawFks = fks instanceof List ? (List<?>) fks : Collections.emptyList();
            } else if (value instanceof Map) {
                rawColumns = (Map<?, ?>) value;
                rawFks = Collections.emptyList();
            } else {
                warnings.add("Table '" + tableName + "' has no columns; skipped.");
                continue;
            }
            Map<String, Column> columns = new LinkedHashMap<>();
            for (Map.Entry<?, ?> col : rawColumns.entrySet()) {
                String name = String.valueOf(col.getKey());
                if (isEtl(name)) continue;
                columns.put(name, normalize(name, col.getValue()));
            }
            List<ForeignKey> fks = new ArrayList<>();
            for (Object fk : rawFks) {
                if (!(fk instanceof Map)) continue;
                Map<?, ?> m = (Map<?, ?>) fk;
                String col = string(m.get("column"));
                String refTable = string(m.get("references_table"));
                String refCol = string(m.get("references_column"));
                if (!col.isEmpty() && !refTable.isEmpty() && !refCol.isEmpty() && !isEtl(col)) {
                    fks.add(new ForeignKey(col, refTable, refCol));
                }
            }
            tables.put(tableName, new Table(tableName, columns, fks));
        }
        return finish(tables, warnings, "JSON");
    }

    /** RIGOR normalize_column: type, primary key, unique and nullable from a type string or a column object. */
    static Column normalize(String name, Object value) {
        Map<?, ?> meta = value instanceof Map ? (Map<?, ?>) value : Collections.emptyMap();
        Object typeValue = value instanceof Map
                ? first(meta, "type", "datatype", "data_type", "sql_type") : value;
        String sqlType = typeValue == null ? "TEXT" : String.valueOf(typeValue);
        String xsd = fixDateType(name, xsdFor(sqlType));
        boolean primary = truthy(meta.get("primary_key")) || truthy(meta.get("pk")) || truthy(meta.get("is_primary_key"));
        boolean unique = truthy(meta.get("unique")) || truthy(meta.get("is_unique"));
        Boolean nullable = parseBool(meta.get("nullable"));
        if (Boolean.TRUE.equals(meta.get("not_null")) || Boolean.TRUE.equals(meta.get("required"))) nullable = false;
        return new Column(name, sqlType, xsd, nullable, unique, primary);
    }

    /** RIGOR sql_type_base + get_xsd_type. */
    static String xsdFor(String sqlType) {
        String base = sqlType.toUpperCase(Locale.ROOT).split("\\(")[0].trim();
        String xsd = SQL_TO_XSD.get(base);
        return xsd == null ? XSD + "string" : xsd;
    }

    /** RIGOR fix_date_type: date/time columns stored as numbers or strings get a date/time type. */
    static String fixDateType(String column, String xsd) {
        String lower = column.toLowerCase(Locale.ROOT);
        if (xsd.equals(XSD + "float") || xsd.equals(XSD + "double") || xsd.equals(XSD + "decimal")
                || xsd.equals(XSD + "string")) {
            for (String token : new String[]{"datetime", "timestamp", "created_at", "updated_at"}) {
                if (lower.contains(token)) return XSD + "dateTime";
            }
            if (lower.contains("date")) return XSD + "date";
            if (lower.endsWith("time") || lower.contains("_time")) return XSD + "time";
        }
        return xsd;
    }

    static boolean isEtl(String column) {
        return ETL_EXACT.contains(column) || column.startsWith("s_");
    }

    /** Python truthiness, as RIGOR's bool(meta.get(...)). */
    private static boolean truthy(Object value) {
        if (value == null) return false;
        if (value instanceof Boolean) return (Boolean) value;
        if (value instanceof Number) return ((Number) value).doubleValue() != 0;
        if (value instanceof String) return !((String) value).isEmpty();
        if (value instanceof Map) return !((Map<?, ?>) value).isEmpty();
        if (value instanceof List) return !((List<?>) value).isEmpty();
        return true;
    }

    /** RIGOR parse_bool. */
    private static Boolean parseBool(Object value) {
        if (value == null) return null;
        if (value instanceof Boolean) return (Boolean) value;
        if (value instanceof String) {
            String lower = ((String) value).toLowerCase(Locale.ROOT);
            return lower.equals("true") || lower.equals("yes") || lower.equals("1")
                    || lower.equals("not null") || lower.equals("non-null");
        }
        return truthy(value);
    }

    private static Object first(Map<?, ?> meta, String... keys) {
        for (String key : keys) {
            Object value = meta.get(key);
            if (truthy(value)) return value;
        }
        return null;
    }

    private static String string(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    // ------------------------------------------------------------------ SQL DDL

    private static final Pattern CREATE_TABLE = Pattern.compile(
            "(?is)CREATE\\s+(?:TEMP(?:ORARY)?\\s+)?TABLE\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?([`\"\\[\\]\\w.]+)\\s*\\(");
    private static final Pattern ALTER_FK = Pattern.compile(
            "(?is)ALTER\\s+TABLE\\s+(?:ONLY\\s+)?([`\"\\[\\]\\w.]+)\\s+ADD\\s+(?:CONSTRAINT\\s+[`\"\\[\\]\\w]+\\s+)?"
            + "FOREIGN\\s+KEY\\s*\\(([^)]*)\\)\\s*REFERENCES\\s+([`\"\\[\\]\\w.]+)\\s*\\(([^)]*)\\)");
    private static final Pattern REFERENCES = Pattern.compile(
            "(?is)\\bREFERENCES\\s+([`\"\\[\\]\\w.]+)\\s*(?:\\(([^)]*)\\))?");

    /**
     * The common part of SQL DDL: CREATE TABLE with column types, PRIMARY KEY, NOT NULL, NULL,
     * UNIQUE and REFERENCES, table-level PRIMARY KEY / UNIQUE / FOREIGN KEY constraints, and
     * ALTER TABLE … ADD FOREIGN KEY. Anything else is listed in {@link #warnings()}.
     */
    public static RigorSchema fromDdl(String text) {
        String sql = stripComments(text);
        Map<String, Table> tables = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>();
        Map<String, Map<String, Object[]>> columnsByTable = new LinkedHashMap<>();
        Map<String, List<ForeignKey>> fksByTable = new LinkedHashMap<>();
        Matcher create = CREATE_TABLE.matcher(sql);
        int consumedUntil = 0;
        List<int[]> spans = new ArrayList<>();
        while (create.find(consumedUntil)) {
            String table = unquote(create.group(1));
            int open = create.end() - 1;
            int close = matchingParen(sql, open);
            if (close < 0) {
                warnings.add("CREATE TABLE " + table + ": unbalanced parentheses; skipped.");
                break;
            }
            spans.add(new int[]{create.start(), close});
            Map<String, Object[]> columns = new LinkedHashMap<>();
            List<ForeignKey> fks = new ArrayList<>();
            Set<String> keyColumns = new HashSet<>();
            Set<String> uniqueColumns = new HashSet<>();
            for (String part : splitTopLevel(sql.substring(open + 1, close))) {
                String item = part.trim();
                if (item.isEmpty()) continue;
                String upper = item.toUpperCase(Locale.ROOT);
                String lead = upper.replaceFirst("^CONSTRAINT\\s+[`\"\\[\\]\\w]+\\s+", "");
                if (lead.startsWith("PRIMARY KEY")) {
                    keyColumns.addAll(names(between(item, lead)));
                } else if (lead.startsWith("UNIQUE")) {
                    List<String> cols = names(between(item, lead));
                    if (cols.size() == 1) uniqueColumns.addAll(cols);
                } else if (lead.startsWith("FOREIGN KEY")) {
                    List<String> cols = names(between(item, lead));
                    Matcher ref = REFERENCES.matcher(item);
                    if (ref.find() && cols.size() == 1) {
                        List<String> refCols = ref.group(2) == null ? Collections.<String>emptyList() : names(ref.group(2));
                        fks.add(new ForeignKey(cols.get(0), unquote(ref.group(1)), refCols.isEmpty() ? "" : refCols.get(0)));
                    } else {
                        warnings.add(table + ": composite or unreadable FOREIGN KEY skipped: " + shorten(item));
                    }
                } else if (lead.startsWith("CHECK") || lead.startsWith("INDEX") || lead.startsWith("KEY ")
                        || lead.startsWith("FULLTEXT") || lead.startsWith("EXCLUDE")) {
                    // Not part of what RIGOR maps.
                } else {
                    String[] words = item.split("\\s+", 3);
                    if (words.length < 2) {
                        warnings.add(table + ": column without a type skipped: " + shorten(item));
                        continue;
                    }
                    String name = unquote(words[0]);
                    String rest = item.substring(words[0].length()).trim();
                    Matcher typeMatch = Pattern.compile("^([A-Za-z][\\w ]*?(?:\\([^)]*\\))?)(?=\\s|$)").matcher(rest);
                    String type = typeMatch.find() ? typeMatch.group(1).trim() : words[1];
                    type = type.replaceFirst("(?i)\\s+(NOT|NULL|PRIMARY|UNIQUE|REFERENCES|DEFAULT|CONSTRAINT|CHECK|AUTO_INCREMENT|AUTOINCREMENT|GENERATED|COLLATE).*$", "");
                    String restUpper = rest.toUpperCase(Locale.ROOT);
                    boolean primary = restUpper.contains("PRIMARY KEY");
                    boolean unique = restUpper.matches("(?s).*\\bUNIQUE\\b.*");
                    Boolean nullable = restUpper.contains("NOT NULL") || primary ? Boolean.FALSE
                            : restUpper.matches("(?s).*\\bNULL\\b.*") ? Boolean.TRUE : null;
                    columns.put(name, new Object[]{type, nullable, unique, primary});
                    Matcher ref = REFERENCES.matcher(rest);
                    if (ref.find()) {
                        List<String> refCols = ref.group(2) == null ? Collections.<String>emptyList() : names(ref.group(2));
                        fks.add(new ForeignKey(name, unquote(ref.group(1)), refCols.isEmpty() ? "" : refCols.get(0)));
                    }
                }
            }
            for (String key : keyColumns) {
                Object[] c = columns.get(key);
                if (c != null) { c[3] = Boolean.TRUE; c[1] = Boolean.FALSE; }
            }
            for (String key : uniqueColumns) {
                Object[] c = columns.get(key);
                if (c != null) c[2] = Boolean.TRUE;
            }
            columnsByTable.put(table, columns);
            fksByTable.put(table, fks);
            consumedUntil = close + 1;
        }
        Matcher alter = ALTER_FK.matcher(sql);
        while (alter.find()) {
            String table = unquote(alter.group(1));
            List<String> cols = names(alter.group(2));
            List<String> refCols = names(alter.group(4));
            if (fksByTable.containsKey(table) && cols.size() == 1) {
                fksByTable.get(table).add(new ForeignKey(cols.get(0), unquote(alter.group(3)),
                        refCols.isEmpty() ? "" : refCols.get(0)));
            }
            spans.add(new int[]{alter.start(), alter.end()});
        }
        for (String statement : leftovers(sql, spans)) {
            warnings.add("Not read (only CREATE TABLE and ALTER TABLE … FOREIGN KEY are): " + shorten(statement));
        }
        if (columnsByTable.isEmpty()) throw new IllegalArgumentException("No CREATE TABLE statement was found.");
        for (Map.Entry<String, Map<String, Object[]>> entry : columnsByTable.entrySet()) {
            Map<String, Column> columns = new LinkedHashMap<>();
            for (Map.Entry<String, Object[]> c : entry.getValue().entrySet()) {
                if (isEtl(c.getKey())) continue;
                Object[] v = c.getValue();
                String type = (String) v[0];
                columns.put(c.getKey(), new Column(c.getKey(), type, fixDateType(c.getKey(), xsdFor(ddlType(type))),
                        (Boolean) v[1], (Boolean) v[2], (Boolean) v[3]));
            }
            List<ForeignKey> fks = new ArrayList<>();
            for (ForeignKey fk : fksByTable.get(entry.getKey())) {
                if (!isEtl(fk.column())) fks.add(fk);
            }
            tables.put(entry.getKey(), new Table(entry.getKey(), columns, fks));
        }
        return finish(tables, warnings, "SQL DDL");
    }

    /** Common DDL spellings mapped onto RIGOR's type names. */
    static String ddlType(String type) {
        String base = type.toUpperCase(Locale.ROOT).split("\\(")[0].trim();
        switch (base) {
            case "NVARCHAR": case "VARCHAR2": case "NCHAR": case "CHARACTER VARYING": case "CHARACTER":
            case "STRING": case "NTEXT": case "MEDIUMTEXT": case "LONGTEXT": case "UUID": case "CITEXT":
                return "VARCHAR";
            case "SERIAL": case "BIGSERIAL": case "SMALLSERIAL": case "MEDIUMINT": case "NUMBER":
                return base.equals("NUMBER") && type.contains(",") ? "DECIMAL" : "INTEGER";
            case "REAL": case "DOUBLE PRECISION": return "DOUBLE";
            case "BIT": return "BOOLEAN";
            case "TIMESTAMPTZ": case "TIMESTAMP WITH TIME ZONE": case "TIMESTAMP WITHOUT TIME ZONE": case "SMALLDATETIME":
            case "DATETIME2":
                return "TIMESTAMP";
            case "BYTEA": case "VARBINARY": case "BINARY": case "LONGBLOB": case "IMAGE": return "BLOB";
            default: return type;
        }
    }

    // ------------------------------------------------------------------ shared

    private static RigorSchema finish(Map<String, Table> tables, List<String> warnings, String format) {
        if (tables.isEmpty()) throw new IllegalArgumentException("The schema has no tables.");
        for (Table table : tables.values()) {
            for (ForeignKey fk : table.foreignKeys()) {
                if (!tables.containsKey(fk.referencesTable())) {
                    warnings.add(table.name() + "." + fk.column() + " references table '" + fk.referencesTable()
                            + "', which is not in the schema; RIGOR leaves that column out.");
                }
            }
        }
        return new RigorSchema(tables, warnings, format);
    }

    private static String stripComments(String text) {
        return text.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("(?m)--[^\\n]*", " ");
    }

    private static int matchingParen(String text, int open) {
        int depth = 0;
        boolean quoted = false;
        for (int i = open; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\'') quoted = !quoted;
            if (quoted) continue;
            if (c == '(') depth++;
            if (c == ')' && --depth == 0) return i;
        }
        return -1;
    }

    private static List<String> splitTopLevel(String body) {
        List<String> parts = new ArrayList<>();
        int depth = 0;
        boolean quoted = false;
        int start = 0;
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c == '\'') quoted = !quoted;
            if (quoted) continue;
            if (c == '(') depth++;
            else if (c == ')') depth--;
            else if (c == ',' && depth == 0) {
                parts.add(body.substring(start, i));
                start = i + 1;
            }
        }
        parts.add(body.substring(start));
        return parts;
    }

    /** The parenthesised list after a table-level keyword. */
    private static String between(String item, String lead) {
        int open = item.indexOf('(', item.length() - lead.length());
        int close = open < 0 ? -1 : item.indexOf(')', open);
        return open < 0 || close < 0 ? "" : item.substring(open + 1, close);
    }

    private static List<String> names(String list) {
        List<String> out = new ArrayList<>();
        for (String name : list.split(",")) {
            String clean = unquote(name.trim().split("\\s+")[0]);
            if (!clean.isEmpty()) out.add(clean);
        }
        return out;
    }

    /** `x`, "x", [x] and schema.x all become x. */
    static String unquote(String name) {
        String clean = name.trim().replaceAll("[`\"\\[\\]]", "");
        int dot = clean.lastIndexOf('.');
        return dot >= 0 ? clean.substring(dot + 1) : clean;
    }

    private static List<String> leftovers(String sql, List<int[]> spans) {
        StringBuilder rest = new StringBuilder(sql);
        for (int[] span : spans) {
            for (int i = span[0]; i <= Math.min(span[1], rest.length() - 1); i++) rest.setCharAt(i, ' ');
        }
        List<String> out = new ArrayList<>();
        for (String statement : rest.toString().split(";")) {
            String s = statement.trim();
            if (!s.isEmpty() && !s.matches("(?is)(SET|BEGIN|COMMIT|USE|PRAGMA|START TRANSACTION|GO)\\b.*")) out.add(s);
        }
        return out;
    }

    private static String shorten(String text) {
        String one = text.replaceAll("\\s+", " ").trim();
        return one.length() > 120 ? one.substring(0, 120) + "…" : one;
    }
}
