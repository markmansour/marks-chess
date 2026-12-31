#!/bin/bash
# Run Elo tournaments on AWS spot instances, split across several machines.
#
#   tools/elo/aws.sh setup     one-time: key pair + security group (SSH from your current IP only)
#   tools/elo/aws.sh start     launch INSTANCES spot instances, upload engines + book, start one slice on each
#   tools/elo/aws.sh status    games finished on each instance
#   tools/elo/aws.sh fetch     download every slice, merge the games and rate them (instances keep running)
#   tools/elo/aws.sh stop      terminate all instances
#   tools/elo/aws.sh ssh       shell on an instance (INSTANCE=n picks which, default 1)
#   tools/elo/aws.sh teardown  delete the key pair and security group (after stop)
#   tools/elo/aws.sh jvm-bench one instance: compare JVM options with jvm-bench.py on JAR, fetch, terminate
#
# Build engines first with build-engines.sh. Settings come from the environment:
#   INSTANCES (default 5), ROUNDS (total, split evenly, rounded up per instance), CONCURRENCY (per instance, default 7),
#   TC, ANCHOR_ELO, SEED (instance n uses SEED+n), INSTANCE_TYPE (default c8g.4xlarge), MAX_HOURS, TRACE,
#   ENGINES_DIR (default $ELO_HOME/engines; uploaded as the remote engines directory).
#   jvm-bench: JAR (engine fat jar, required), BENCH_ARGS (extra jvm-bench.py arguments), BENCH_JARS
#   (more jars to compare, named in --variant label|opts|jars/<parent dir>/e.jar),
#   JVM_BENCH_MAX_MINUTES (self-terminate deadline, default 20). It runs on Amazon Linux 2023.
#
# Cost guard: every instance shuts itself down (and terminates) after MAX_HOURS (default 8), even if
# this script is never run again. A failed launch terminates every instance it started.
set -Eeuo pipefail

ELO_HOME=${ELO_HOME:-$HOME/.cache/chess-elo}
REGION=${AWS_REGION:-$(aws configure get region)}
INSTANCE_TYPE=${INSTANCE_TYPE:-c8g.4xlarge}
INSTANCES=${INSTANCES:-5}
MAX_HOURS=${MAX_HOURS:-8}
JVM_BENCH_MAX_MINUTES=${JVM_BENCH_MAX_MINUTES:-20}   # a run takes about 5 minutes
SSH_USER=${SSH_USER:-ubuntu}                          # login user of the instance image
ENGINES_DIR=${ENGINES_DIR:-$ELO_HOME/engines}
NAME=chess-elo
KEY=$HOME/.ssh/$NAME.pem
STATE=$ELO_HOME/aws-instances          # one instance id per line
TOOLS=$(cd "$(dirname "$0")" && pwd)
SSH_OPTS=(-i "$KEY" -o StrictHostKeyChecking=accept-new -o "UserKnownHostsFile=$ELO_HOME/aws-known-hosts"
          -o ConnectTimeout=10 -o ServerAliveInterval=30)

aws_() { aws --region "$REGION" "$@"; }
ids() { [ -s "$STATE" ] && cat "$STATE" || { echo "no instances recorded; run start" >&2; exit 1; }; }
host_of() { aws_ ec2 describe-instances --instance-ids "$1" --query 'Reservations[0].Instances[0].PublicIpAddress' --output text; }
on() { local h=$1; shift; ssh "${SSH_OPTS[@]}" "$SSH_USER@$h" "$@"; }
# Run a local script on a host as root, fed over stdin (safe to retry: the file is reopened each time).
on_script() { on "$1" "sudo bash -s" < "$2"; }
# Retry a command a few times: SSH to fresh instances occasionally drops. Every step is safe to repeat.
retry() { local i; for i in 1 2 3 4; do "$@" && return 0; echo "retrying ($i): $*" >&2; sleep 10; done; "$@"; }
# Terminate instances and cancel their spot requests; stale "active" requests otherwise count against the
# account's spot quota and block the next launch.
kill_instances() {
  [ $# -gt 0 ] || return 0
  # A failed lookup must not stop the terminate call below.
  reqs=$(aws_ ec2 describe-instances --instance-ids "$@" --query 'Reservations[].Instances[].SpotInstanceRequestId' --output text) || reqs=
  aws_ ec2 terminate-instances --instance-ids "$@" > /dev/null
  [ -n "$reqs" ] && aws_ ec2 cancel-spot-instance-requests --spot-instance-request-ids $reqs > /dev/null
  return 0
}
terminate() { kill_instances "$@"; rm -f "$STATE"; }

setup() {
  mkdir -p "$ELO_HOME"
  if ! aws_ ec2 describe-key-pairs --key-names "$NAME" > /dev/null 2>&1; then
    aws_ ec2 create-key-pair --key-name "$NAME" --key-type ed25519 --query KeyMaterial --output text > "$KEY"
    chmod 600 "$KEY"
    echo "created key pair $NAME ($KEY)" >&2
  elif [ ! -f "$KEY" ]; then
    echo "key pair $NAME exists in AWS but $KEY is missing; delete it with" >&2
    echo "  aws --region $REGION ec2 delete-key-pair --key-name $NAME" >&2
    echo "and re-run setup to create a fresh one" >&2
    exit 1
  fi

  vpc=$(aws_ ec2 describe-vpcs --filters Name=isDefault,Values=true --query 'Vpcs[0].VpcId' --output text)
  sg=$(aws_ ec2 describe-security-groups --filters "Name=group-name,Values=$NAME" "Name=vpc-id,Values=$vpc" \
       --query 'SecurityGroups[0].GroupId' --output text)
  if [ "$sg" = "None" ]; then
    sg=$(aws_ ec2 create-security-group --group-name "$NAME" --description "chess Elo tournaments: SSH from owner IP" \
         --vpc-id "$vpc" --query GroupId --output text)
    echo "created security group $sg" >&2
  fi

  # Allow SSH from the current public IP only, replacing any older address.
  old=$(aws_ ec2 describe-security-groups --group-ids "$sg" --query 'SecurityGroups[0].IpPermissions' --output json)
  [ "$old" != "[]" ] && aws_ ec2 revoke-security-group-ingress --group-id "$sg" --ip-permissions "$old" > /dev/null
  ip=$(curl -fsS https://checkip.amazonaws.com | tr -d '[:space:]')
  aws_ ec2 authorize-security-group-ingress --group-id "$sg" --protocol tcp --port 22 --cidr "$ip/32" > /dev/null
  echo "$sg"
}

# Prepare one instance and start its slice of the tournament. Runs in the background, one per instance.
provision() {
  local id=$1 n=$2 rounds=$3 seed=$4 h
  trap - ERR   # failures exit this background job; start() decides what to terminate
  h=$(host_of "$id")
  for _ in $(seq 60); do on "$h" true 2>/dev/null && break; sleep 5; done
  on "$h" true
  retry rsync -az -e "ssh ${SSH_OPTS[*]}" "$TOOLS"/*.sh "$SSH_USER@$h:elo/"
  retry rsync -az --delete -e "ssh ${SSH_OPTS[*]}" "$ENGINES_DIR/" "$SSH_USER@$h:elo/engines/"
  retry rsync -az -e "ssh ${SSH_OPTS[*]}" "$ELO_HOME/books/8moves_v3.pgn" "$SSH_USER@$h:elo/books/"
  retry on "$h" "sudo bash elo/remote-bootstrap.sh"   # skips anything already installed
  # Start once: a retry after a dropped connection must not launch a second tournament. mkdir is
  # atomic, so exactly one call claims the start; a losing retry launches nothing and leaves run.out alone.
  # The & sits in the braces so it backgrounds tournament.sh alone, with its output redirected.
  # Backgrounding a whole "check || start" list forks a subshell that holds this ssh session's
  # stdout open until the tournament ends, so the session (and start) hung for the whole run.
  retry on "$h" "cd elo || exit 1; if mkdir started 2>/dev/null; then { ELO_HOME=\$HOME/elo OUT=\$HOME/elo/run TC='${TC:-10+0.1}' \
           ROUNDS='$rounds' SEED='$seed' CONCURRENCY='${CONCURRENCY:-7}' ANCHOR_ELO='${ANCHOR_ELO:-1320}' TRACE='${TRACE:-0}' \
           nohup ./tournament.sh > run.out 2>&1 < /dev/null & }; fi; sleep 2; [ -e run/settings.txt ]"
  echo "instance $n ($id, $h): $rounds rounds, seed $seed"
}

start() {
  if [ -s "$STATE" ]; then
    live=$(aws_ ec2 describe-instances --instance-ids $(cat "$STATE") \
           --query 'Reservations[].Instances[?State.Name==`pending`||State.Name==`running`].InstanceId' --output text 2>/dev/null || true)
    [ -n "$live" ] && { echo "instances still running: $live; stop them first" >&2; exit 1; }
  fi
  [ -d "$ENGINES_DIR" ] || { echo "no engines in $ENGINES_DIR; run build-engines.sh first" >&2; exit 1; }

  sg=$(setup)
  ami=$(aws_ ssm get-parameter --name /aws/service/canonical/ubuntu/server/24.04/stable/current/arm64/hvm/ebs-gp3/ami-id \
        --query Parameter.Value --output text)
  userdata=$(mktemp)
  printf '#!/bin/bash\nshutdown -h +%d\n' $((MAX_HOURS * 60)) > "$userdata"   # the CLI base64-encodes it

  # Launch up to INSTANCES; carry on with however many spot capacity allows.
  aws_ ec2 run-instances --image-id "$ami" --instance-type "$INSTANCE_TYPE" --key-name "$NAME" \
       --security-group-ids "$sg" --count "1:$INSTANCES" \
       --instance-market-options 'MarketType=spot,SpotOptions={SpotInstanceType=one-time,InstanceInterruptionBehavior=terminate}' \
       --instance-initiated-shutdown-behavior terminate \
       --block-device-mappings 'DeviceName=/dev/sda1,Ebs={VolumeSize=20,VolumeType=gp3,DeleteOnTermination=true}' \
       --user-data "file://$userdata" \
       --tag-specifications "ResourceType=instance,Tags=[{Key=Name,Value=$NAME}]" \
       --query 'Instances[].InstanceId' --output text | tr '\t' '\n' > "$STATE"
  launched=($(cat "$STATE"))   # bash 3.2 (macOS) has no mapfile
  echo "launched ${#launched[@]} x $INSTANCE_TYPE spot (self-terminate after ${MAX_HOURS}h): ${launched[*]}"

  # From here on, any failure terminates every instance rather than leaving them billing.
  trap 'echo "provisioning failed; terminating all instances" >&2; terminate "${launched[@]}"' ERR
  aws_ ec2 wait instance-running --instance-ids "${launched[@]}"

  local total=${ROUNDS:-56} count=${#launched[@]} base=${SEED:-$(( (RANDOM << 15) | RANDOM ))}
  local per=$(( (total + count - 1) / count )) logs=$ELO_HOME/aws-logs pids=() n=0
  mkdir -p "$logs"
  for id in "${launched[@]}"; do
    n=$((n + 1))
    provision "$id" "$n" "$per" $((base + n)) > "$logs/$id.log" 2>&1 &
    pids+=($!)
  done

  # Keep the instances that started; terminate only the ones that failed after retries.
  ok=() bad=()
  for i in "${!pids[@]}"; do
    if wait "${pids[$i]}"; then ok+=("${launched[$i]}"); tail -1 "$logs/${launched[$i]}.log"
    else bad+=("${launched[$i]}"); echo "instance ${launched[$i]} failed; log: $logs/${launched[$i]}.log" >&2; fi
  done
  [ ${#ok[@]} -gt 0 ] || false   # none started: the ERR trap terminates everything
  trap - ERR
  if [ ${#bad[@]} -gt 0 ]; then
    kill_instances "${bad[@]}"
    echo "terminated failed instances: ${bad[*]}" >&2
  fi
  printf '%s\n' "${ok[@]}" > "$STATE"
  echo "${#ok[@]} instances x $per rounds = $((${#ok[@]} * per)) of $total rounds; check with: $0 status"
}

status() {
  n=0
  for id in $(ids); do
    n=$((n + 1))
    h=$(host_of "$id")
    printf 'instance %d (%s): ' "$n" "$id"
    on "$h" 'f=elo/run/cutechess.log; printf "%s games, %s losses on time%s\n" \
             "$(grep -c "Finished game" $f 2>/dev/null || true)" "$(grep -c "^Finished game.*loses on time" $f 2>/dev/null || true)" \
             "$([ -f elo/run/DONE ] && echo ", DONE")"' || echo "unreachable"
  done
}

fetch() {
  out=$ELO_HOME/runs/aws-$(date +%Y%m%d-%H%M%S)
  mkdir -p "$out"
  for id in $(ids); do
    rsync -az -e "ssh ${SSH_OPTS[*]}" "$SSH_USER@$(host_of "$id"):elo/run/" "$out/$id/"
  done
  # Merge the slices: bayeselo rates the combined games; rate.sh reads the combined log for failures.
  cat "$out"/i-*/games.pgn > "$out/games.pgn"
  cat "$out"/i-*/cutechess.log > "$out/cutechess.log"
  for id in $(ids); do echo "$id: $(head -1 "$out/$id/settings.txt")"; done > "$out/settings.txt"
  cp "$(ls "$out"/i-*/engines.txt | head -1)" "$out/engines.txt"
  echo "$out"
  anchor=$(grep -o 'anchor=[^ ]*' "$out/settings.txt" | head -1 | cut -d= -f2)
  "$TOOLS/rate.sh" "$out" "$anchor"
}

# Launch one instance, run jvm-bench.py on JAR under tournament-like load, fetch the results, terminate.
jvm_bench() {
  [ -f "${JAR:-}" ] || { echo "set JAR to the engine fat jar" >&2; exit 1; }
  # BENCH_JARS: space-separated jar paths, each uploaded as jars/<parent dir name>/e.jar. Paths may not
  # contain spaces; parent names must be distinct and safe to use in a remote shell command.
  local -a bench_jars=()
  local seen=" " j name
  read -r -a bench_jars <<< "${BENCH_JARS:-}"
  for j in ${bench_jars[@]+"${bench_jars[@]}"}; do
    [ -f "$j" ] || { echo "BENCH_JARS: no such file: $j" >&2; exit 1; }
    name=$(basename "$(dirname "$j")")
    [[ $name =~ ^[A-Za-z0-9._-]+$ ]] || { echo "BENCH_JARS: parent directory name must match [A-Za-z0-9._-]+: $j" >&2; exit 1; }
    [[ $seen == *" $name "* ]] && { echo "BENCH_JARS: two jars share the parent directory name $name" >&2; exit 1; }
    seen+="$name "
  done
  [ -s "$STATE" ] && { echo "instances recorded in $STATE; stop them first" >&2; exit 1; }
  [[ $JVM_BENCH_MAX_MINUTES =~ ^[1-9][0-9]*$ ]] || { echo "JVM_BENCH_MAX_MINUTES must be a positive integer" >&2; exit 1; }
  SSH_USER=ec2-user
  sg=$(setup)
  ami=$(aws_ ssm get-parameter --name /aws/service/ami-amazon-linux-latest/al2023-ami-kernel-default-arm64 \
        --query Parameter.Value --output text)
  userdata=$(mktemp)
  # Tight deadline: if this script loses contact (laptop closed), the instance still ends soon.
  printf '#!/bin/bash\nshutdown -h +%d\n' "$JVM_BENCH_MAX_MINUTES" > "$userdata"
  id=$(aws_ ec2 run-instances --image-id "$ami" --instance-type "$INSTANCE_TYPE" --key-name "$NAME" \
       --security-group-ids "$sg" --count 1 \
       --instance-market-options 'MarketType=spot,SpotOptions={SpotInstanceType=one-time,InstanceInterruptionBehavior=terminate}' \
       --instance-initiated-shutdown-behavior terminate \
       --block-device-mappings 'DeviceName=/dev/xvda,Ebs={VolumeSize=20,VolumeType=gp3,DeleteOnTermination=true}' \
       --user-data "file://$userdata" \
       --tag-specifications "ResourceType=instance,Tags=[{Key=Name,Value=$NAME-jvm-bench}]" \
       --query 'Instances[0].InstanceId' --output text)
  # Terminate on any exit: success, failure or Ctrl-C. Set before anything else can fail.
  trap 'terminate "$id"; echo "terminated $id at $(date -u +%FT%TZ)"' EXIT
  echo "$id" > "$STATE"
  echo "launched $id ($INSTANCE_TYPE spot, Amazon Linux 2023, self-terminate after ${JVM_BENCH_MAX_MINUTES} min) at $(date -u +%FT%TZ)"
  aws_ ec2 wait instance-running --instance-ids "$id"
  h=$(host_of "$id")
  for _ in $(seq 60); do on "$h" true 2>/dev/null && break; sleep 5; done
  retry on_script "$h" "$TOOLS/jvm-bench-bootstrap.sh"   # installs rsync, so it runs before the uploads
  retry rsync -az -e "ssh ${SSH_OPTS[*]}" "$TOOLS"/jvm-bench.py "$SSH_USER@$h:elo/"
  retry rsync -az -e "ssh ${SSH_OPTS[*]}" "$JAR" "$SSH_USER@$h:elo/engine.jar"
  # BENCH_JARS: extra jars to compare (each uploaded as jars/<name>/e.jar, keyed by its parent directory);
  # name them in BENCH_ARGS variants, e.g. --variant 'fast|-XX:+UseSerialGC|jars/fast/e.jar'.
  for j in ${bench_jars[@]+"${bench_jars[@]}"}; do
    name=$(basename "$(dirname "$j")")
    retry on "$h" "mkdir -p 'elo/jars/$name'"
    retry rsync -az -e "ssh ${SSH_OPTS[*]}" "$j" "$SSH_USER@$h:elo/jars/$name/e.jar"
  done
  # pipefail: a failed benchmark (e.g. node counts differ) must fail this step, not hide behind tee.
  # Keep its status and fetch whatever it wrote first: the EXIT trap deletes the instance and its logs.
  local status=0
  on "$h" "set -o pipefail; cd elo && python3 jvm-bench.py engine.jar --out out ${BENCH_ARGS:-} 2>&1 | tee out.txt" || status=$?
  out=$ELO_HOME/runs/jvm-bench-$(date +%Y%m%d-%H%M%S)
  mkdir -p "$out"
  rsync -az -e "ssh ${SSH_OPTS[*]}" "$SSH_USER@$h:elo/out.txt" "$SSH_USER@$h:elo/out" "$out/" || true
  echo "results: $out"
  [ "$status" -eq 0 ] || { echo "jvm-bench failed (exit $status)" >&2; exit "$status"; }
}

stop() {
  all=($(ids))
  terminate "${all[@]}"
  echo "terminating ${#all[@]} instances: ${all[*]}"
}

teardown() {
  [ -s "$STATE" ] && { echo "instances still recorded; run stop first" >&2; exit 1; }
  vpc=$(aws_ ec2 describe-vpcs --filters Name=isDefault,Values=true --query 'Vpcs[0].VpcId' --output text)
  sg=$(aws_ ec2 describe-security-groups --filters "Name=group-name,Values=$NAME" "Name=vpc-id,Values=$vpc" \
       --query 'SecurityGroups[0].GroupId' --output text)
  [ "$sg" != "None" ] && aws_ ec2 delete-security-group --group-id "$sg" && echo "deleted security group $sg"
  aws_ ec2 delete-key-pair --key-name "$NAME" > /dev/null && rm -f "$KEY" && echo "deleted key pair $NAME"
}

case ${1:-} in
  setup) setup > /dev/null; echo "ready";;
  start) start;;
  status) status;;
  fetch) fetch;;
  stop) stop;;
  teardown) teardown;;
  jvm-bench) jvm_bench;;
  ssh) shift; on "$(host_of "$(ids | sed -n "${INSTANCE:-1}p")")" "$@";;
  *) sed -n '2,20p' "$0"; exit 1;;
esac
