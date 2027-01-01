def published:
  select(.draft == false and .published_at != null and (.tag_name | type == "string"));

if $channel != "beta" and $channel != "stable" then
  error("Unknown upstream channel")
else
  [add[] | published |
    select(if $channel == "beta" then
      .prerelease == true and (.tag_name | test("^v?[0-9]+\\.[0-9]+\\.[0-9]+-beta\\.[0-9]+$"))
    else
      .prerelease == false and (.tag_name | test("^v?[0-9]+\\.[0-9]+\\.[0-9]+$"))
    end)] |
  if length == 0 then null
  else {tag: (max_by(.published_at) | .tag_name), channel: $channel}
  end
end
