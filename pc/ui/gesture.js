// Deltas are normalized to 1080 high. Ignore tiny click jitter, not fast swipes.
// Match PcControls.strike: upward wins ties, horizontal hooks travel inward.
const travel=24
export function dragDirection(left,x,y){
  if(-y>=travel && -y>=Math.abs(x))return 'UPPER'
  if((left?x:-x)>=travel && Math.abs(x)>Math.abs(y))return 'HOOK'
  return ''
}
