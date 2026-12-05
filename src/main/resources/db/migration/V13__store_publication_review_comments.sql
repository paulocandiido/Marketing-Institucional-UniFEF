CREATE TABLE publication_review_comments (
    id UUID PRIMARY KEY,
    destination_id UUID NOT NULL REFERENCES publication_destinations(id),
    content_revision BIGINT NOT NULL CHECK (content_revision > 0),
    author_id UUID NOT NULL REFERENCES app_users(id),
    message VARCHAR(1000) NOT NULL CHECK (length(trim(message)) > 0),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX publication_review_comments_destination ON publication_review_comments(destination_id,created_at DESC,id);
