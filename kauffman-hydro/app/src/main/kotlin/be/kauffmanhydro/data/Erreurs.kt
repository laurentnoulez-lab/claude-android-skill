package be.kauffmanhydro.data

/** Erreur de règle métier, affichée telle quelle à l'utilisateur. */
class ErreurMetier(message: String) : Exception(message)
