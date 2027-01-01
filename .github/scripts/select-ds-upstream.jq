def published:
  select(.draft == false and .published_at != null and (.tag_name | type == "string"));

[add[] | published |
  select(.prerelease == true and
    (.tag_name | test("^v?[0-9]+\\.[0-9]+\\.[0-9]+-beta\\.[0-9]+$")))] as $betas |
[add[] | published |
  select(.prerelease == false and
    (.tag_name | test("^v?[0-9]+\\.[0-9]+\\.[0-9]+$")))] as $stable |
if ($betas | length) > 0 then
  {tag: ($betas | max_by(.published_at) | .tag_name), channel: "beta"}
elif ($stable | length) > 0 then
  {tag: ($stable | max_by(.published_at) | .tag_name), channel: "stable"}
else
  error("No published upstream beta or stable release")
end
