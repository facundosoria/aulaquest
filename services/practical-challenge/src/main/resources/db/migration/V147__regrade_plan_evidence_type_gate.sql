-- Whether the mandatory condition of a bug-fixing or refactoring challenge held for a retest run. Additive and
-- nullable: null means no gate was recorded (every existing row, every other challenge type), and no row is touched.
ALTER TABLE attempt_regrade_plan_evidence ADD COLUMN type_gate_met boolean;
