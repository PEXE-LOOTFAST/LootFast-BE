-- Luồng ticket back-office: NEW -> ACKNOWLEDGED (ghi người nhận) -> IN_PROGRESS
-- -> ESCALATED (bắt buộc lý do) -> DONE (kèm kết quả RESOLVED/REJECTED).
ALTER TABLE support_tickets
    ADD COLUMN assignee_id BIGINT REFERENCES users(id),
    ADD COLUMN acknowledged_at TIMESTAMPTZ,
    ADD COLUMN escalation_reason VARCHAR(1000),
    ADD COLUMN escalated_at TIMESTAMPTZ,
    ADD COLUMN outcome VARCHAR(16);

-- IN_REVIEW cũ: người nhận là người đổi trạng thái gần nhất. Không xác định được thì trả về NEW.
UPDATE support_tickets t
SET assignee_id = (
        SELECT e.actor_user_id FROM ticket_events e
        WHERE e.ticket_id = t.id AND e.action = 'STATUS_CHANGED' AND e.actor_user_id IS NOT NULL
        ORDER BY e.created_at DESC, e.id DESC
        LIMIT 1),
    acknowledged_at = t.updated_at
WHERE t.status = 'IN_REVIEW';

UPDATE support_tickets
SET status = CASE WHEN assignee_id IS NULL THEN 'NEW' ELSE 'IN_PROGRESS' END,
    acknowledged_at = CASE WHEN assignee_id IS NULL THEN NULL ELSE acknowledged_at END
WHERE status = 'IN_REVIEW';

UPDATE support_tickets SET status = 'NEW' WHERE status = 'OPEN';
UPDATE support_tickets SET status = 'DONE', outcome = 'RESOLVED' WHERE status = 'RESOLVED';
UPDATE support_tickets SET status = 'DONE', outcome = 'REJECTED' WHERE status = 'REJECTED';

-- CLOSED cũ: lấy kết quả từ quyết định gần nhất trong lịch sử.
UPDATE support_tickets t
SET status = 'DONE',
    outcome = COALESCE((
        SELECT CASE e.action WHEN 'REJECTED' THEN 'REJECTED' ELSE 'RESOLVED' END
        FROM ticket_events e
        WHERE e.ticket_id = t.id AND e.action IN ('RESOLVED', 'REJECTED')
        ORDER BY e.created_at DESC, e.id DESC
        LIMIT 1), 'RESOLVED')
WHERE t.status = 'CLOSED';

ALTER TABLE support_tickets
    ADD CONSTRAINT ck_support_tickets_status
        CHECK (status IN ('NEW', 'ACKNOWLEDGED', 'IN_PROGRESS', 'ESCALATED', 'DONE')),
    ADD CONSTRAINT ck_support_tickets_outcome
        CHECK ((status = 'DONE' AND outcome IN ('RESOLVED', 'REJECTED'))
               OR (status <> 'DONE' AND outcome IS NULL)),
    ADD CONSTRAINT ck_support_tickets_assignee
        CHECK (status NOT IN ('ACKNOWLEDGED', 'IN_PROGRESS') OR assignee_id IS NOT NULL),
    ADD CONSTRAINT ck_support_tickets_escalation
        CHECK (status <> 'ESCALATED' OR escalation_reason IS NOT NULL);

-- Tìm ticket một nhân viên đang giữ (trả về hàng đợi khi vô hiệu hóa nhân viên).
CREATE INDEX idx_support_tickets_assignee ON support_tickets (assignee_id)
    WHERE assignee_id IS NOT NULL;
