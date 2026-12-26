-- The day the user signed up, which is what the right to cancel is counted from. Earlier than start_date (the first
-- payment) for a free trial. Empty for anything they already had.
alter table calendar_events add column joined_on date;
