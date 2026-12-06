-- A subsection is a section nested one level below another section. Course
-- content already references course_section, so it can be assigned to either.
ALTER TABLE course_section
    ADD COLUMN parent_section_id UUID REFERENCES course_section(id);

CREATE INDEX idx_course_section_parent_order
    ON course_section (parent_section_id, order_index)
    WHERE is_active = TRUE;
