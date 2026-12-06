package ar.edu.utn.frc.tup.p4.entities;

/** Zone of the network a student confirmed from, compared with the one of the professor. */
@SuppressWarnings("PMD.CommentSize")
public enum NetworkZone {
    /** Same network as the professor. */
    CAMPUS,

    /** A different network, such as mobile data. */
    EXTERNAL,

    /** One of the addresses is not known. */
    UNKNOWN
}
