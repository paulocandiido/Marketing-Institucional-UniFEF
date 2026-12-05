-- Additive capability; existing publications, media and receipts are preserved.
ALTER TABLE publications DROP CONSTRAINT publications_format_check;
ALTER TABLE publications ADD CONSTRAINT publications_format_check CHECK (format IN ('POST','CAROUSEL','STORY','REEL'));
ALTER TABLE publication_media DROP CONSTRAINT publication_media_content_type_check;
ALTER TABLE publication_media ADD CONSTRAINT publication_media_content_type_check CHECK (content_type IN ('image/png','image/jpeg','video/mp4'));
