-- Freeze the component ids the private evaluation declares (components[].component_id plus selected_components of
-- tests/composition-evaluation.json) as a JSON array of strings, so a dispatch that grades with the frozen tests
-- commit sends the Sandbox only stacks of components the evaluation declares, without reading Git. Additive and
-- nullable: a publication stored before this column, or whose evaluation could not be read, has NULL and its dispatch
-- reads the evaluation at the tests commit it sends instead.
ALTER TABLE practical_publications ADD COLUMN declared_components jsonb;
