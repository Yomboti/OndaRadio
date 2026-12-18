(function(root){
  "use strict";
  const DEFAULT_MARGIN=10;
  function rangeFor(target,margin){
    const center=Number(target)||0,delta=margin==null?DEFAULT_MARGIN:Number(margin);
    if(center<=0)return null;
    return {min:center-delta,max:center+delta,center};
  }
  function matches(bitrate,target,margin){
    const range=rangeFor(target,margin);
    const value=Number(bitrate)||0;
    return !range ? true : value>0&&value>=range.min&&value<=range.max;
  }
  function filter(variants,target,getBitrate,margin){
    const list=Array.isArray(variants)?variants:[];
    if(!Number(target))return list.slice();
    return list.filter(item=>matches(getBitrate?getBitrate(item):item&&item.bitrate,target,margin));
  }
  function pickClosest(variants,target,getBitrate){
    const list=Array.isArray(variants)?variants:[];
    const bitrate=item=>Number(getBitrate?getBitrate(item):item&&item.bitrate)||0;
    return list.slice().filter(item=>bitrate(item)>0).sort((a,b)=>
      Math.abs(bitrate(a)-Number(target))-Math.abs(bitrate(b)-Number(target)) ||
      bitrate(b)-bitrate(a)
    )[0]||null;
  }
  const api={DEFAULT_MARGIN,rangeFor,matches,filter,pickClosest};
  if(typeof module!=="undefined"&&module.exports)module.exports=api;
  root.OndaQualityPolicy=api;
})(typeof globalThis!=="undefined"?globalThis:this);
