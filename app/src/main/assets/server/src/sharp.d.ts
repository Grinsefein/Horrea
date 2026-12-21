// `sharp` is an optional native dependency; declare it so typechecking works without it installed.
declare module 'sharp' {
  const sharp: any;
  export default sharp;
}
