// Screen-space deltas are normalized to 1080 high. The larger axis wins.
// Keep thresholds in step with PcControls.release and its boundary tests.
export function dragDirection(left,x,y){
  if(-y>=42 && -y>=Math.abs(x))return 'UPPER'
  if((left?x:-x)>=42 && Math.abs(x)>Math.abs(y))return 'HOOK'
  return ''
}
export function motion(left,ms,x,y){
  const drag=ms>=180 && dragDirection(left,x,y)
  return drag || (left?'JAB':'CROSS')
}
