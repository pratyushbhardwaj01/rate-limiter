# Helpers for the recorded demo (docs/demo/demo.tape).
# burst N <curl args...>  sends N requests and prints each status code: 200 in green, anything else in red.
burst() {
  local n=$1; shift
  local i code
  for i in $(seq 1 "$n"); do
    code=$(curl -s -o /dev/null -w '%{http_code}' "$@")
    if [ "$code" = 200 ]; then printf '\033[1;32m%s\033[0m ' "$code"; else printf '\033[1;31m%s\033[0m ' "$code"; fi
  done
  echo
}
export PS1='\[\033[1;36m\]$\[\033[0m\] '
