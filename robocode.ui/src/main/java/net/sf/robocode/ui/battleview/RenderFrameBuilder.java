package net.sf.robocode.ui.battleview;

import net.sf.robocode.battle.snapshot.RobotSnapshot;
import net.sf.robocode.settings.ISettingsManager;
import net.sf.robocode.ui.renderframe.proto.RenderFrame;
import net.sf.robocode.ui.renderframe.proto.RenderOptions;
import robocode.BattleRules;
import robocode.control.snapshot.IBulletSnapshot;
import robocode.control.snapshot.IRobotSnapshot;
import robocode.control.snapshot.ITurnSnapshot;

import java.awt.geom.Arc2D;

/**
 * Builds a {@link RenderFrame} protobuf message from a turn snapshot and rendering context.
 * Extracts all data needed by an external Vulkan pipeline to render the battle in 3D.
 */
public class RenderFrameBuilder {

    private final ISettingsManager settingsManager;

    public RenderFrameBuilder(ISettingsManager settingsManager) {
        this.settingsManager = settingsManager;
    }

    public RenderFrame build(ITurnSnapshot snapshot, BattleRules battleRules,
                             int viewWidth, int viewHeight) {
        RenderFrame.Builder frame = RenderFrame.newBuilder();

        frame.setRound(snapshot.getRound());
        frame.setTurn(snapshot.getTurn());
        frame.setBattlefieldWidth(battleRules.getBattlefieldWidth());
        frame.setBattlefieldHeight(battleRules.getBattlefieldHeight());
        frame.setViewWidth(viewWidth);
        frame.setViewHeight(viewHeight);
        frame.setSentryBorderSize(battleRules.getSentryBorderSize());
        frame.setRenderOptions(buildRenderOptions());

        // Robots
        for (IRobotSnapshot robot : snapshot.getRobots()) {
            frame.addRobots(buildRobotSnapshot(robot));
        }

        // Bullets
        for (IBulletSnapshot bullet : snapshot.getBullets()) {
            frame.addBullets(buildBulletSnapshot(bullet));
        }

        return frame.build();
    }

    private RenderOptions buildRenderOptions() {
        return RenderOptions.newBuilder()
                .setDrawRobotName(settingsManager.getOptionsViewRobotNames())
                .setDrawRobotEnergy(settingsManager.getOptionsViewRobotEnergy())
                .setDrawScanArcs(settingsManager.getOptionsViewScanArcs())
                .setDrawGround(settingsManager.getOptionsViewGround())
                .setDrawExplosions(settingsManager.getOptionsViewExplosions())
                .setDrawExplosionDebris(settingsManager.getOptionsViewExplosionDebris())
                .setDrawSentryBorder(settingsManager.getOptionsViewSentryBorder())
                .setForceBulletColor(settingsManager.getOptionsRenderingForceBulletColor())
                .build();
    }

    private net.sf.robocode.ui.renderframe.proto.RobotSnapshot buildRobotSnapshot(IRobotSnapshot robot) {
        net.sf.robocode.ui.renderframe.proto.RobotSnapshot.Builder b =
                net.sf.robocode.ui.renderframe.proto.RobotSnapshot.newBuilder();

        b.setRobotIndex(robot.getRobotIndex());
        b.setTeamIndex(robot.getTeamIndex());
        b.setContestantIndex(robot.getContestantIndex());
        b.setName(nullToEmpty(robot.getName()));
        b.setShortName(nullToEmpty(robot.getShortName()));
        b.setVeryShortName(nullToEmpty(robot.getVeryShortName()));
        b.setTeamName(nullToEmpty(robot.getTeamName()));
        b.setState(robot.getState().getValue());
        b.setEnergy(robot.getEnergy());
        b.setVelocity(robot.getVelocity());
        b.setBodyHeading(robot.getBodyHeading());
        b.setGunHeading(robot.getGunHeading());
        b.setRadarHeading(robot.getRadarHeading());
        b.setGunHeat(robot.getGunHeat());
        b.setX(robot.getX());
        b.setY(robot.getY());
        b.setBodyColor(robot.getBodyColor());
        b.setGunColor(robot.getGunColor());
        b.setRadarColor(robot.getRadarColor());
        b.setScanColor(robot.getScanColor());
        b.setIsDroid(robot.isDroid());
        b.setIsSentryRobot(robot.isSentryRobot());

        // Extract scan arc from concrete RobotSnapshot
        if (robot instanceof RobotSnapshot) {
            Arc2D scanArc = ((RobotSnapshot) robot).getScanArc();
            if (scanArc != null) {
                b.setScanArcX(scanArc.getX());
                b.setScanArcY(scanArc.getY());
                b.setScanArcWidth(scanArc.getWidth());
                b.setScanArcHeight(scanArc.getHeight());
                b.setScanArcAngleStart(scanArc.getAngleStart());
                b.setScanArcAngleExtent(scanArc.getAngleExtent());
                b.setScanArcType(scanArc.getArcType());
            }
        }

        return b.build();
    }

    private net.sf.robocode.ui.renderframe.proto.BulletSnapshot buildBulletSnapshot(IBulletSnapshot bullet) {
        return net.sf.robocode.ui.renderframe.proto.BulletSnapshot.newBuilder()
                .setBulletId(bullet.getBulletId())
                .setOwnerIndex(bullet.getOwnerIndex())
                .setVictimIndex(bullet.getVictimIndex())
                .setState(bullet.getState().getValue())
                .setX(bullet.getX())
                .setY(bullet.getY())
                .setPaintX(bullet.getPaintX())
                .setPaintY(bullet.getPaintY())
                .setPower(bullet.getPower())
                .setColor(bullet.getColor())
                .setHeading(bullet.getHeading())
                .setFrame(bullet.getFrame())
                .setIsExplosion(bullet.isExplosion())
                .setExplosionImageIndex(bullet.getExplosionImageIndex())
                .build();
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
