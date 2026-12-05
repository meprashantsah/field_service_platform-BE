-- An administrator may hold many branches; manager, office staff and field engineer have exactly one.
CREATE FUNCTION identity_one_staff_grant() RETURNS trigger AS $$
BEGIN
    IF (SELECT code FROM identity_role WHERE id = NEW.role_id) <> 'ADMIN'
       AND EXISTS (
            SELECT 1
            FROM identity_user_branch_grant g
            JOIN identity_role r ON r.id = g.role_id
            WHERE g.user_id = NEW.user_id AND g.id <> NEW.id AND r.code <> 'ADMIN') THEN
        RAISE EXCEPTION 'identity_one_staff_grant: a person has one branch for a staff role'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER identity_one_staff_grant
    BEFORE INSERT OR UPDATE OF user_id, role_id ON identity_user_branch_grant
    FOR EACH ROW EXECUTE FUNCTION identity_one_staff_grant();
