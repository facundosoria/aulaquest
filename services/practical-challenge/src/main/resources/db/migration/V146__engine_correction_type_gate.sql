-- Whether the mandatory condition of a bug-fixing or refactoring challenge held for this correction. Additive and
-- nullable: null means no gate was recorded (every correction that already exists, every other challenge type, and
-- bug-fixing attempts graded under the historical rule), and no existing row is touched.
ALTER TABLE engine_corrections ADD COLUMN type_gate_met boolean;
