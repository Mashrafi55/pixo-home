package org.retrolauncher

/**
 * White lilies; see [Scene]. One line is one row of cells: a letter is a shade and the
 * number after it how many cells have it. `a` is empty, `b` to `e` go from shadow to light, `f` is a stamen and `g` an edge.
 */
object Lily {
    // How much ink each shade gets. On a dark colour the ink is the light one, so there the light parts have the most.
    val DARK = floatArrayOf(0f, .13f, .34f, .55f, .76f, .05f, .10f)
    val LIGHT = floatArrayOf(0f, .24f, .30f, .20f, .11f, .62f, .52f)
    /** Calmer, for behind the texts on home. */
    val DARK_HOME = floatArrayOf(0f, .13f, .25f, .37f, .47f, .04f, .08f)
    val LIGHT_HOME = floatArrayOf(0f, .22f, .28f, .19f, .11f, .5f, .42f)

    const val ROWS = 150

    /** Goes through a drawing packed like this one. Calls [run] with the column, the row, how many cells, and the shade. */
    inline fun read(t: String = CELLS, run: (x: Int, y: Int, n: Int, shade: Int) -> Unit) {
        var x = 0
        var y = 0
        var i = 0
        while (i < t.length) {
            val c = t[i++]
            if (c == '\n') {
                x = 0
                y++
                continue
            }
            var n = 0
            while (i < t.length && t[i] in '0'..'9') n = n * 10 + (t[i++] - '0')
            if (n == 0) n = 1
            run(x, y, n, c - 'a')
            x += n
        }
    }

    const val CELLS = """a67c2a39
a66dc3a38
a65d2c3a38
a64ed2c3a38
a63e2d2c3a38
a61e4d2c4a37
a60e5d2c4a37
a59de5d2c4a37
a45c2a11de6d2c4a37
a45c3a10de5d3c4a37
a45c4a8de6d2c5a37
a45c5a6d2e6d2c4ga37
a46c2d2ca5de6d3c4ga37
a46c2d3a4de7d2c5ga37
a46c2d4a2d2e6d3c5ga37
a46c2d5ade7d3c5ga37
a46c2d2e2dae6cd3c5gca37
a46c2d2e2ge7cd3c5gca10c4a23
a47cd2e2ge6c2d2c6gca8dc5a23
a47c2de2ge6cd3c6gca6cd3c3a24
a47c2dege7cd3c5gc2a5c2d4c2a24
a47c2dege6cd3c6gc2a3c3d4c2a25
a47c2dge7cd3c5gc3a2c2d4c3a26
a48cdge6c2d2c6gc3ac2d5c3a26
a48cdge6cd3c6gc2gc2d5c3a27
a29c2a16gd2ge6cd3c5gd2gd7c3a28
a28c4a15gdge6c2d2c6gdgd3ed3c4a28
a28cd2c2a13bcg2e6cd3c5gdgd2e3dc5a29
a28cd3c2a12c2g2de5cd3c4gdgd2e3d2c4a30
a18ca9cd3c2a11bc2g2de4cd3c5g2d2e3d2c4a31
a17c2a10d4c2a10bc2g2d2e3cd3c4g2d2e4dc5a31
a17c2a10d4c2a10b3gd3e3cd2c3dgdge5c6a32
a17dca10cd3c2a10b3gd4ecd3c3dg2e6c5a33
a16cdca10cd3c3a8b4gd5cd2c3dg2e6c5a34
a8c3a5cdca11cd3c2a8b4gcd4cd2c2dgdge6c4a35
a8c4a4cdca11cd3c2a9b3gcd3cd2c3gdge6c3a37
a8c2ec2a4c2a12g4ca2c6ag2bgcd3cd2c2dgdge5c3a38
a8ce3c2a3dca11c5ac3d2e2d3cg2cd2c2dc3gdge5c3a39
a8cde3c2a2dc2a7c9gd3e3d3c3gd2cd2c2gdge6c2a40
b3a5cde5a3dca5c9d2cgd2e3d3c3dgdcdc2ad2ge4c4a40
b4a4c2de4da2d2ca3c7d3ed2gd2e2d3c4dg2cdcdadge5c3a41
b5a3c2d2e4a2gd2a2cd8e3d2gd7c5gcgd2a2dge4d2ca42
b7ac3d2e2gae2g2acde3d3e5d2ge2d5c6gcga4e4cd2a3c7a33
b6cdac2d3ge5dacde3de2ce3d2cg4d4c6gca5e3c2g2e2c3e3c3a32
b6cd2ac2dge5d2gcde6ce3dg3e3g2d2c6gca4e3c2ge11c3a31
c2b5cd2gd2ae3d2c2dgde6ce2g2e8gdc6gca4ed2g2e11c4a31
bc3b3c2d2ga2e2c5dgde6cege11gdc5gca3ed2ge2c4de3d2c4a32
db2cb4c2d3ae2c6dgd2e4cge13gc5gca3edge2c5d2ed2c4a33
c3b6cd3ge2c6dgcd2e3ge15gc3gbca3g2e3c5d3c4a35
c4b6c2d2ged8gcd2ege17gc2gb2a2cge3dc3d4c3a37
c3b6c4dgcde2de3dgc2d2ge18gcgb2acge3d2c3d2c3a39
c3b9c3gce6d2gc2ge19dgb3acge2d3c2d2c2a41
dc3b10cgc3e4d2gc2ge20dgba2cged2c2d3a44
dc4b11gc3e3d3gcge20dgbabge2d2cd2a3d9a9c4a21
b2c3g3b2c3b4gc2d5cgcgde3d2e14d2gacged4a2d14a5c8a19
b2a3c3g5c2b3gc3dc4gd8e14d2acged2gad18a3c2e3dc3a18
a4c2d6cg4bcgc7gd9e3de9d2gcge2ad21ac2e4d2c3a17
a4c2d3e3d3c2g4c6gd11ede10d2gbg2d3e2d18ge4d3c4a16
a4c6e4d6g2c5gd13e10d2gbgd2e7d16ge3d3c5a15
a5c6d5e5dgc4gd14e10dgcgde9d15gd6c5a15
a13c4e5dgc4gd13e10d2ad2e10d13gd6c7a14
a14c5e4dgc3gd14e10dad2e11d11gd4cd2c7a14
a16c3d2e4gc2gd14e11gd2e11d11gd2c13a13
a18c4e4gcgd15e10gd2e10d11ged2c13a13
a20c4e3g2d15e11gde9d2e4d5ge2d2c12a14
a22gcd2e2a2d15e10gde8d2e6d3ge3d2c11ga14
a15c8ag2de2ad15e10ge8d2e7d2ge4dcdc9gcb4a10
a12c14ag2ad15e10ge7d2e7d2ge5dcdc5dc2gdfc2b4a8
a11e3d3c10d2ad16e9ge6d2e7d2ae6cd2c3d3cgdf2c4b3a7
a9e6d5c8d2ad15e9ge14d2a2e6cd8gdfb2c4b3a7
a8e8d4c8d3gd15e8ge4de8d2a3e5cd8gdfb2c6b3a6
a7e9d4c9d2gd15e8ge3d2e7d2a3e5c2d7gdfb3c7b2a6
a6de9d4c9d3gd10fd4e6gde11d2a4e5cd8gfdc10b3a5
a6e10d3c11d3gd9fd4e6gde10d2a5e4c2d7gfd2cfc5b6a5
a5ce10d2c13d3gd8fd5e2fe2gd2e9da5e5ced2e2d2gd4f2c3b2f2b3a6
a5ce10d2c14d3gd7e2d6fd2gde8g2a6e4c2e4d2gd5fc2f5b3a7
a5de9d2c16d3gd7ed6fdgd2e3g5e2d3e2ag3ece5dgd5fc3b6a9
a4cde9d2c15d5g2d5e2d2f2ed2gd3g2e14d2g3e3dgd5fdc3b3f2a10
a5de9dc8d15gfd4ed2ededgd2g2e16d5g2egd9cb2f3a11
a5ce8d2c4d4c4d11cfed3e2de3dgdfd3e15d7gd10bf3a13
a7c2d14e5c5d6cfe3d2e4dadefd4e14d7cgd8bf2a15
a12c4d4e13c9de2ae4ae3fd4e13d8c2gdc2b2a20
a15c2d2e16d2c5d2e5ae2ac3d4e13d7c3ga24
a17c2e17d3c7e4a2c4d10e9d4c5a24
a20cd4e12d3c4de4a3c6d9e9d3c6a23
a22c3d3e9g5fe3a2e2a2c7d7e9d4c7a22
a25c2d2e2g6e4dfd3a3e2fc7d5e11d6c5a22
a31e11fd2gd3aefc7d3e14d8c3a21
a28e15c2gdcd2afc7d3e18d4c3a21
a26e17cgd2c2d2acd4c6e17d4c4a20
a24de16c2dgd3cd3g2d3cd3e2c5e12d4c5a19
a23de16cd3gd3cd5gd2cd3e7c5e6d5c5ga18
a22de16c2d2gd4cd6gd5e6d6c4d6c6gb2a16
a21de16c2d3gd4c2d6g2d3e5d14c9gb3a15
a19cde16c2d4gd5cd8gd2e5d2c21gc2b3a13
a19d2e15d7gd5cd9gd2e3d2c22gc3b3a12
a18cd2e14d8gd5cd10gd5c23gc4b2a12
a17cd4e12d9gd5cd11gd3c24gc5b2a11
a16c2d5e10d10gd6cd11a3c23gc6b3a10
a15c2d6e8c2d10ad6cd11ba11c12g2c8b2a10
a15cd7e7c2d11ad6cd12a15bac3g3b4c5b3a10
a14c2d7e6c2d7c3da2d6c2d11ca11b6agb9c3b3a10
a14c2d6e6cd4c8a3d7cd11ca9b8a7b10a10
a13c2d6e6c2d2c10a3d7cd11c2a7b9a9b8a10
a13c2d5e5c2d3c10a4cd6cd10c3a6b10a10b7a10
a12c3d4e5c2d2c11a5c2d5c2d9c3a5b10a11b6a11
a12c3d3e4d2cd2c11a7cd6cd8c4a4b10a13b5a11
a12c3d3e4d3c12a8c2d5cd7c5a4b10a13b5a11
a11c4d3e3d3c12a9c3d4cd4c9a2b10a14b4a12
a11c4d3ed3c13a10c4d3cd2c11a2b9a8b5a2b3a13
a11c4d6c12a13c19bab9a5b9a2b3a13
a11c4d5c12a14c19bab7a5b10a3b2a14
a11c4d4c11a16c19bab6a4b12a19
a11c18a17c19bab4a4b13a20
a11c17a19c18ba8b13a21
a12c14a21c18b2a6b13a22
a12c12a23c17b3a5b13a23
a13c9a26c16b3a4b13a24
a15c4a29c16b3a3b12a26
a49c14ab3a2b12a27
a17ca18b12ac14ab3ab12a10b8a10
a15c5a15b15c12a2b3ab10a7b14a9
a14c7a14b15c12a2b12a6b17a9
a13c2d4c2a15b15c10a3b10a5b19a10
a13cd5c2a17b13c10a3b8a5b19a12
a12c2d6c2a18b12c8a4b5a7b19a13
ac3a8cd7c2a19b12c6b2a3b4a7b19a14
cd2c3a5c2d7c2a21b10c6b3a2b4a5b19a16
d5c2a4c3d6c2a23b9c4b4a2b4a4b19a17
d6c2a3c4d4c4a24b16ab4a3b19a18
d6c2a2c13a27b18a3b17a20
d6c3ac13a29b16a2b16a22
d6c3ac3d2c8a31b14ab15a24
c3d3c3acd4c7a3c2d2ca29b9ab13a26
c8gcd5c5fcac2d5c2a32b15a29
c8gcd4c4fcfgc3d6c2a31b13a17b3a11
a2c6gd5c4fc2ac2d7c3a8b11a11b11a12b17a4
a3c5gd5c6gc3d7c2a8b15a8b8a11b22a3
a4gc2dgd5c5gc4fd6c2a8b17a6b4a12b25a3
a2c3gd2gd5c4gc2fc2fd5c2a10b17a5b4a10b25a5
c6gdgd4c4gc3fc2d5c2a12b18a3b4a8b26a6
c4d3g2d4cdcgdc4dg6a17b16a2b4a6b27a7
c2d6gd4cdgdc2g4d5ca19b15ab4a5b26a9
c2d7gd3cgdcg2c2d7c5a17b18a3b26a11
c2d7gd3cg3c3d9c6a17b15a3b26a12
ac3d6gdcg2c5d2c2d8c5a18b12a2b25a14
a2c8gdg2c10d9c5a20b9ab24a16
a3c8gc12d11c4a24b27a18
a5c2d2cgc12d13c4a23b24a21
a7d2gc7d2c3d14c4a24b20a24"""
}
