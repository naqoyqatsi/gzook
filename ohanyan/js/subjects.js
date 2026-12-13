/** A subject title as the portal sends it ("Մաթեմատիկա VI"), with stray whitespace collapsed. */
export function subject(title) {
  return title.trim().replace(/\s+/g, ' ');
}
