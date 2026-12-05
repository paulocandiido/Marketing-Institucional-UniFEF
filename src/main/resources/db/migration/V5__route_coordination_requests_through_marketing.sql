-- Coordination sends material to Marketing. Only Marketing forwards approvals.
ALTER TABLE publication_destinations ADD COLUMN approval_requested_by UUID REFERENCES app_users(id);
ALTER TABLE publication_destinations DROP CONSTRAINT publication_destinations_status_check;
ALTER TABLE publication_destinations ADD CONSTRAINT publication_destinations_status_check
    CHECK (status IN ('DRAFT','REQUESTED','PENDING_APPROVAL','READY','SCHEDULED','SUSPENDED','SENDING','SIMULATED','FAILED','UNKNOWN'));

-- Legacy unfinished course approvals did not record a Marketing requester.
-- Return them for explicit forwarding; preserve completed/unknown results,
-- all attempts, receipts and the immutable audit trail.
UPDATE publication_destinations
SET status=CASE WHEN status='SUSPENDED' THEN 'SUSPENDED' ELSE 'REQUESTED' END,
    approval='PENDING', approved_revision=NULL,
    approved_by=NULL, approval_reason=NULL, approved_at=NULL,
    confirmed_revision=NULL,
    problem='Solicitacao anterior precisa ser encaminhada pelo Marketing para aprovacao.'
WHERE current AND required_approver='COORDINATION' AND status NOT IN ('SIMULATED','UNKNOWN','DRAFT');
