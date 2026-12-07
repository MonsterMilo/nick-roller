# ---- Nick Roller in the fake game
L="$W/home/logs/prism.log"; O="$W/out.txt"
sent() { grep -c "SERVER GOT C01PacketChatMessage $1\$" "$O" || true; }
wait_sent() { local n=$1; shift; for _ in $(seq 1 100); do [ "$(sent "$1")" -ge "$n" ] && return 0; sleep 0.1; done; fail "'$1' wasn't sent $n times (sent $(sent "$1"))"; }
ROLL="/nick help setrandom"
nickbook() {   # Hypixel's nick book for a name
  printf '{"text":"","extra":["We'"'"'ve generated a random username for you:\\n\\n",{"text":"%s","bold":true},"\\n\\n\\n",{"text":"       USE NAME","color":"dark_green","bold":true,"underlined":true,"clickEvent":{"action":"run_command","value":"/nick actuallyset %s respawn"}},"\\n",{"text":"       TRY AGAIN","clickEvent":{"action":"run_command","value":"/nick help setrandom"}}]}' "$1" "$1"; }
wait_for "$L" "enabled Nick Roller"
say "/prism set nick-roller rolling.gap 1"
# not in a lobby: refused
flag location "mini1 BEDWARS - BEDWARS_FOUR_FOUR Lighthouse"
wait_for "$L" "location .*mini1"
say "/nickroll"
wait_for "$O" "Go to a lobby first"
flag location "lobby1 BEDWARS lobby1 LOBBY -"
wait_for "$L" "location .*lobby1"
say "/nickroll test Jooob" "/nickroll test Steve"
wait_for "$O" "§fJooob§7 would be claimed §8- §7§atripled vowel"
wait_for "$O" "§fSteve§7 wouldn.t be claimed §8- §7§cno filter matched"
echo "ok  refused outside a lobby, /nickroll test"

say "/nickroll"
wait_for "$O" "Rolling nicks"
wait_sent 1 "$ROLL"
flag system "Generating a unique random name. Please wait..."
B=$(grep -c "GAME RECV CLIENTBOUND S3FPacketCustomPayload" "$O")
flag book "$(nickbook Steve)"
sleep 0.5
grep "GAME CHAT" "$O" | grep -q "Generating a unique random name" && fail "Hypixel's wait line showed"
[ "$(grep -c "GAME RECV CLIENTBOUND S3FPacketCustomPayload" "$O")" = "$B" ] || fail "the book opened (Hide the book is on)"
wait_sent 2 "$ROLL"   # Steve didn't pass: the next roll a second later
flag book "$(nickbook Jooob)"
wait_for "$O" "Found §.Jooob§7 (tripled vowel) §a\[Claim\] §c\[Skip\] HOVER{.*} BUTTON{§a\[Claim\]|§7Click to claim §fJooob|RUN_COMMAND /nickroll claim} BUTTON{§c\[Skip\]|§7Click to keep rolling|RUN_COMMAND /nickroll skip}"
grep -q "card shown: Jooob" "$L" || fail "no Name found card"
sleep 3
[ "$(sent "$ROLL")" = 2 ] || fail "kept rolling while a name waited for Claim or Skip"
grep -q "C01PacketChatMessage /nick actuallyset" "$O" && fail "claimed without asking"
say "/nickroll status"
wait_for "$O" "waiting for Claim or Skip on §.Jooob"
echo "ok  rolls, hides the book and wait lines, Ask first waits with Claim and Skip buttons (no time limit)"

say "/nickroll skip"
wait_for "$O" "Skipped §.Jooob"
wait_sent 3 "$ROLL"
flag book "$(nickbook Amaaazing)"   # legacy: claimed right away
wait_for "$O" "SERVER GOT C01PacketChatMessage /nick actuallyset Amaaazing respawn"
flag system "Processing request. Please wait..."
flag system "You are now nicked as Amaaazing!"
wait_for "$O" "Nicked as §.Amaaazing§7 after §.3§7 rolls"
grep "GAME CHAT" "$O" | grep -q "Processing request" && fail "the claim's wait line showed"
sleep 1.5
[ "$(sent "$ROLL")" = 3 ] || fail "rolled after the claim"
say "/nickroll history"
wait_for "$O" "§fAmaaazing §8- §73 rolls, [0-9]*s, legacy nick §8("
grep -q '"name":"Amaaazing","rolls":3' "$W/home/data/nick-roller/history.jsonl" || fail "history not saved"
echo "ok  Skip rolls on, a legacy nick is claimed right away, Nicked as line, history"

# a waiting name is dropped when you change server
say "/nickroll"
wait_sent 4 "$ROLL"
flag book "$(nickbook Zaaach)"
wait_for "$O" "Found §.Zaaach"
flag location "lobby2 BEDWARS lobby2 LOBBY -"
wait_for "$O" "Didn't claim §.Zaaach§7: you changed server."
say "/nickroll claim"
wait_for "$O" "No name is waiting to be claimed"
echo "ok  a server change drops the waiting name"

# three rolls without a book: stops
say "/nickroll"
wait_sent 5 "$ROLL"
wait_sent 7 "$ROLL"
for _ in $(seq 1 60); do grep -q "Nick Roller stopped (no book came back, 3 times in a row)" "$O" && break; sleep 0.1; done
grep -q "Nick Roller stopped (no book came back, 3 times in a row)" "$O" || fail "didn't stop after three rolls without a book"
sleep 1.5
[ "$(sent "$ROLL")" = 7 ] || fail "rolled after stopping"
# a claim Hypixel never confirms
say "/prism set nick-roller rolling.askFirst false"
say "/nickroll"
wait_sent 8 "$ROLL"
flag book "$(nickbook Yeeet)"
wait_for "$O" "SERVER GOT C01PacketChatMessage /nick actuallyset Yeeet respawn"
wait_for "$O" "Couldn.t confirm §.Yeeet"
# Hypixel confirms with its closing book; /nickroll while claiming is refused
say "/nickroll"
wait_sent 9 "$ROLL"
flag book "$(nickbook Wooow)"
wait_for "$O" "SERVER GOT C01PacketChatMessage /nick actuallyset Wooow respawn"
say "/nickroll"
wait_for "$O" "Claiming Wooow, wait a moment"
[ "$(sent "$ROLL")" = 9 ] || fail "rolled while claiming"
flag book '{"text":"","extra":["You have finished setting up your nickname!\n\nYou are now nicked as ",{"text":"Wooow","bold":true},"."]}'
wait_for "$O" "Nicked as §.Wooow§7 after"
# Hypixel says slow down: it waits longer before the next roll
say "/nickroll"
wait_sent 10 "$ROLL"
flag system "You are sending commands too fast! Please slow down."
sleep 1.5
[ "$(sent "$ROLL")" = 10 ] || fail "didn't wait longer after a slow down"
wait_sent 11 "$ROLL"
say "/nickroll status"
wait_for "$O" "Last problem: §cYou are sending commands too fast"
say "/nickroll"
wait_for "$O" "Nick Roller stopped after"
# stop by hand
say "/nickroll"
wait_sent 12 "$ROLL"
say "/nickroll"
wait_for "$O" "Nick Roller stopped after"
# a book with no name (Hypixel saying to wait): logged, the next roll waits longer, it keeps rolling
say "/nickroll"
wait_sent 13 "$ROLL"
flag book '{"text":"","extra":["Please wait before ",{"text":"generating","bold":true}," another name!"]}'
wait_for "$L" "book without a name: Please wait before generating another name!"
sleep 1.4
[ "$(sent "$ROLL")" = 13 ] || fail "didn't wait longer after a book with no name"
wait_sent 14 "$ROLL"
say "/nickroll status"
wait_for "$O" "Last problem: §cHypixel's book: Please wait before generating"
say "/nickroll"
wait_for "$O" "Nick Roller stopped after"
grep -q "ERROR.*nick-roller\|Exception.*nickroller" "$L" && fail "errors: $(grep -n 'nick-roller\|nickroller' "$L" | tail -5)"
echo "ok  stops after 3 failed rolls, an unconfirmed claim, stop by hand, no errors"
echo "NICK ROLLER PASSED"
